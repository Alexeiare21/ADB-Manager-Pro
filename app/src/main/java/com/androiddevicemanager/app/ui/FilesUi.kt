package com.androiddevicemanager.app.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.androiddevicemanager.app.*
import com.androiddevicemanager.app.adb.*
import com.androiddevicemanager.app.net.size
import java.io.File
import java.text.DateFormat
import java.util.Date

private class Pane(val place: Place, val name: String, path: String, val root: String) {
    var path by mutableStateOf(path); var items by mutableStateOf<List<Item>?>(null); var error by mutableStateOf<String?>(null)
    var picked by mutableStateOf<Set<String>>(emptySet()); var turn by mutableIntStateOf(0)
    fun go(p: String) { path = p; picked = emptySet(); items = null }
    val chosen get() = items.orEmpty().filter { it.path in picked }
}
private class Clip(val from: Place, val items: List<Item>, val move: Boolean)

private var clip by mutableStateOf<Clip?>(null)

@Composable fun FilesScreen(d: Device, l: Link) {
    val (ok, ask) = rememberFileAccess()
    val phone = remember { Pane(Phone, "Este teléfono", Phone.ROOT, Phone.ROOT) }
    val box = remember { Pane(Remote(l, d.id), d.name, "/sdcard", "/sdcard") }
    var side by rememberSaveable { mutableStateOf("box") }; var sort by rememberSaveable { mutableStateOf("name") }; var hidden by rememberSaveable { mutableStateOf(false) }; var menu by remember { mutableStateOf(false) }
    val done = Tasks.all.count { !it.active }
    LaunchedEffect(done) { phone.turn++; box.turn++ }
    fun start(from: Pane, to: Place, dir: String, items: List<Item>, move: Boolean, where: String) {
        Tasks.run(if (items.size == 1) items[0].name else "${items.size} elementos", where, d.id) { transfer(from.place, items, to, dir, move) }; from.picked = emptySet(); Ui.say(if (move) "Moviendo" else "Copiando")
    }
    Page("Archivos", d.name, actions = {
        Box { IconButton({ menu = true }) { Icon(Icons.AutoMirrored.Rounded.Sort, "Ordenar y mostrar") }
            DropdownMenu(menu, { menu = false }) {
                listOf("name" to "Por nombre", "time" to "Más recientes primero", "size" to "Más grandes primero").forEach { (k, t) -> DropdownMenuItem({ Text(t) }, { sort = k; menu = false }, trailingIcon = { if (sort == k) Icon(Icons.Rounded.Check, "Elegido") }) }
                HorizontalDivider(); DropdownMenuItem({ Text("Mostrar ocultos") }, { hidden = !hidden; menu = false }, trailingIcon = { if (hidden) Icon(Icons.Rounded.Check, "Activado") })
            } }
    }) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth > 680.dp
            @Composable fun pane(p: Pane, o: Pane, m: Modifier) = Column(m) {
                if (p === phone && !ok) Empty(Icons.Rounded.FolderOff, "Falta un permiso", "Android pide autorizar el acceso a todos los archivos para copiarlos desde aquí y hacia aquí.") { Big("Dar permiso", onClick = ask) }
                else PaneView(p, o, sort, hidden, if (p === phone) "a ${d.name}" else "a este teléfono", ok) { items, move, dir ->
                    if (dir != null) clip?.let { c -> start(if (c.from.id == phone.place.id) phone else box, p.place, dir, c.items, c.move, "En ${p.name}"); clip = null }
                    else start(p, o.place, o.path, items, move, "A ${o.name}, ${o.path}")
                }
            }
            if (wide) Row(Modifier.fillMaxSize()) { Column(Modifier.weight(1f)) { Heading("Este teléfono"); pane(phone, box, Modifier.weight(1f)) }; VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant); Column(Modifier.weight(1f).padding(start = 8.dp)) { Heading(d.name); pane(box, phone, Modifier.weight(1f)) } }
            else Column {
                PrimaryTabRow(if (side == "box") 0 else 1, containerColor = MaterialTheme.colorScheme.background) { Tab(side == "box", { side = "box" }, text = { Text(d.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }); Tab(side != "box", { side = "phone" }, text = { Text("Este teléfono") }) }
                if (side == "box") pane(box, phone, Modifier.weight(1f)) else pane(phone, box, Modifier.weight(1f))
            }
        }
    }
}

private fun icon(i: Item) = if (i.dir) Icons.Rounded.Folder else when (i.name.substringAfterLast('.', "").lowercase()) {
    "apk", "apks", "xapk", "apkm" -> Icons.Rounded.Android; "jpg", "jpeg", "png", "webp", "gif", "heic" -> Icons.Rounded.Image; "mp4", "mkv", "avi", "mov", "ts", "webm" -> Icons.Rounded.Movie
    "mp3", "m4a", "flac", "ogg", "wav" -> Icons.Rounded.MusicNote; "zip", "rar", "7z", "gz" -> Icons.Rounded.FolderZip; else -> Icons.AutoMirrored.Rounded.InsertDriveFile
}

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun PaneView(p: Pane, o: Pane, sort: String, hidden: Boolean, other: String, canSend: Boolean, copy: (List<Item>, Boolean, String?) -> Unit) = Column(Modifier.fillMaxSize()) {
    LaunchedEffect(p.path, p.turn) {
        p.error = null
        try { p.items = p.place.list(p.path); p.picked = p.picked.intersect(p.items!!.map { it.path }.toSet()) } catch (e: java.util.concurrent.CancellationException) { throw e } catch (e: Throwable) { p.items = emptyList(); p.error = explain(e) }
    }
    var drives by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(Unit) { drives = runCatching { p.place.let { pl -> if (pl is Remote) pl.link.sh("ls /storage").out.split(Regex("\\s+")) else App.it.getExternalFilesDirs(null).mapNotNull { it?.path?.removePrefix("/storage/")?.substringBefore('/') } }.filter { it.isNotBlank() && it != "emulated" && it != "self" }.map { "/storage/$it" } }.getOrDefault(emptyList()) }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp)) {
        val places = listOf("Principal" to p.root, "Descargas" to "${p.root}/Download", "Fotos" to "${p.root}/DCIM", "Videos" to "${p.root}/Movies") + drives.map { "USB o SD ${it.substringAfterLast('/')}" to it }
        places.forEach { (t, k) -> FilterChip(p.path == k, { p.go(k) }, { Text(t) }) }
    }
    val up = p.path.trimEnd('/').substringBeforeLast('/').ifBlank { "/" }
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ p.go(up) }, enabled = p.path != "/" && !(p.place is Phone && p.path == p.root)) { Icon(Icons.Rounded.ArrowUpward, "Subir una carpeta") }
        Text(p.path, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        IconButton({ Ui.prompt = Prompt("Carpeta nueva en ${p.name}", "Nombre", "", "Crear") { n -> Ui.act("Carpeta creada") { p.place.mkdir("${p.path.trimEnd('/')}/${safeName(n)}"); p.turn++ } } }) { Icon(Icons.Rounded.CreateNewFolder, "Carpeta nueva") }
        IconButton({ p.turn++ }) { Icon(Icons.Rounded.Refresh, "Actualizar") }
    }
    val list = p.items
    val shown = remember(list, sort, hidden) { list.orEmpty().filter { hidden || !it.name.startsWith(".") }.sortedWith(compareByDescending<Item> { it.dir }.then(when (sort) { "time" -> compareByDescending { it.time }; "size" -> compareByDescending { it.size }; else -> compareBy { it.name.lowercase() } })) }
    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = 16.dp)) {
        if (list == null) item { Loading("Abriendo la carpeta") }
        else if (p.error != null) item { Empty(Icons.Rounded.FolderOff, "No se puede abrir", p.error!!) }
        else if (shown.isEmpty()) item { Empty(Icons.Rounded.FolderOpen, "Carpeta vacía", "Marca archivos en el otro lado y cópialos aquí.") }
        items(shown, { it.path }) { i ->
            val on = i.path in p.picked
            fun flip() { p.picked = if (on) p.picked - i.path else p.picked + i.path }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.background)
                .combinedClickable(onLongClick = ::flip, onLongClickLabel = "Marcar") { if (i.dir && p.picked.isEmpty()) p.go(i.path) else flip() }.padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon(i), null, Modifier.size(28.dp), if (i.dir) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 9.dp)) {
                    Text(i.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text((if (i.dir) "" else size(i.size) + " · ") + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(i.time)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Checkbox(on, { flip() })
            }
        }
    }
    val c = clip
    if (p.picked.isNotEmpty()) Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.fillMaxWidth().padding(12.dp), Arrangement.spacedBy(8.dp)) {
            val n = p.chosen
            Big("Copiar ${if (n.size == 1) "" else "${n.size} "}$other", Icons.Rounded.SwapHoriz, enabled = canSend) { copy(n, false, null) }
            Text("Destino: ${o.path}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Soft("Copiar", Icons.Rounded.ContentCopy) { clip = Clip(p.place, n, false); p.picked = emptySet() }
                Soft("Mover", Icons.Rounded.ContentCut) { clip = Clip(p.place, n, true); p.picked = emptySet() }
                if (n.size == 1) Soft("Renombrar", Icons.Rounded.Edit) { Ui.prompt = Prompt("Renombrar", "Nombre nuevo", n[0].name, "Guardar") { v -> Ui.act("Renombrado") { p.place.move(n[0].path, n[0].path.substringBeforeLast('/') + "/" + safeName(v)); p.picked = emptySet(); p.turn++ } } }
                if (n.size == 1 && p.place is Phone && !n[0].dir) Soft("Abrir", Icons.AutoMirrored.Rounded.OpenInNew) { openFile(File(n[0].path)) }
                Soft("Eliminar", Icons.Rounded.Delete, danger = true) { Ui.ask("¿Eliminar ${if (n.size == 1) n[0].name else "${n.size} elementos"}?", "Se borra de ${p.name}. No se puede deshacer.", "Eliminar", true) { Ui.act("Eliminado") { p.place.delete(n.map { it.path }); p.picked = emptySet(); p.turn++ } } }
                Soft("Todo") { p.picked = shown.map { it.path }.toSet() }
                Soft("Ninguno") { p.picked = emptySet() }
            }
        }
    } else if (c != null && (c.from.id == p.place.id || c.from.id == o.place.id)) Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.spacedBy(8.dp)) { Box(Modifier.weight(1f)) { Big("${if (c.move) "Mover" else "Pegar"} aquí (${c.items.size})", Icons.Rounded.ContentPaste) { copy(c.items, c.move, p.path) } }; Soft("Cancelar", modifier = Modifier.height(54.dp)) { clip = null } }
    }
}
