package com.androiddevicemanager.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.androiddevicemanager.app.*
import com.androiddevicemanager.app.adb.*
import com.androiddevicemanager.app.net.Share
import com.androiddevicemanager.app.net.size
import com.flyfishxu.kadb.exception.AdbPairAuthException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class Tool(val title: String, val hint: String, val icon: ImageVector) {
    TIME("Fecha y hora", "Corregir el reloj y la zona", Icons.Rounded.Schedule),
    INSTALL("Instalar apps", "APK, APKS, XAPK y APKM", Icons.Rounded.InstallMobile),
    APPS("Aplicaciones", "Abrir, quitar, permisos", Icons.Rounded.Apps),
    FILES("Archivos", "Copiar en los dos sentidos", Icons.Rounded.Folder),
    REMOTE("Control remoto", "Flechas, volumen, teclado", Icons.Rounded.SettingsRemote),
    SCREEN("Ver pantalla", "Imagen en vivo y toques", Icons.Rounded.ScreenShare),
    DOWNLOAD("Descargar app", "Por código o enlace", Icons.Rounded.CloudDownload),
    TOOLS("Herramientas", "Reiniciar, capturas, ajustes", Icons.Rounded.Build),
    INFO("Información", "Batería, memoria, red", Icons.Rounded.Info),
    TERMINAL("Terminal", "Comandos ADB", Icons.Rounded.Terminal),
}

sealed interface Screen {
    data object Home : Screen
    data object Add : Screen
    data class Pair(val host: String = "", val port: String = "") : Screen
    data class Dev(val id: String) : Screen
    data class On(val id: String, val tool: Tool) : Screen
    data object TaskList : Screen
    data object Sharing : Screen
    data object Settings : Screen
    data object Help : Screen
}

/** Conexión en curso, con su aviso y su botón de cancelar. */
object Dial {
    var to by mutableStateOf<String?>(null)
    private var job: Job? = null
    fun run(name: String, open: Boolean = true, block: suspend () -> Device) {
        if (to != null) return
        to = name
        job = App.scope.launch {
            try {
                val d = block()
                if (open) { Nav.home(); Nav.go(Screen.Dev(d.id)) } else Ui.say("Conectado con ${d.name}")
            } catch (e: CancellationException) { throw e } catch (e: Throwable) {
                if (generateSequence<Throwable>(e) { it.cause }.take(5).any { it is AdbPairAuthException })
                    Ui.ask("Falta emparejar", explain(e), "Emparejar") { Nav.go(Screen.Pair(name.substringBefore(':').takeIf { it.matches(Regex("[0-9.]+")) }.orEmpty())) }
                else Ui.ask("No se pudo conectar", explain(e), "Reintentar") { run(name, open, block) }
            } finally { to = null }
        }
    }
    fun stop() { job?.cancel(); to = null }
    fun device(d: Device, open: Boolean = true) = if (Hub.links[d.id]?.online == true) { if (open) Nav.go(Screen.Dev(d.id)); Unit } else run(d.name, open) { Hub.connect(d) }
}

@Composable fun Root() {
    BackHandler(Nav.stack.size > 1) { Nav.back() }
    val keep = rememberSaveableStateHolder()
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))) {
            Column {
                Box(Modifier.weight(1f)) {
                    val s = Nav.stack.last()
                    keep.SaveableStateProvider("${Nav.stack.size}$s") {
                        when (s) {
                            Screen.Home -> HomeScreen()
                            Screen.Add -> AddScreen()
                            is Screen.Pair -> PairScreen(s)
                            is Screen.Dev -> DeviceScreen(s.id)
                            is Screen.On -> ToolScreen(s.id, s.tool)
                            Screen.TaskList -> TasksScreen()
                            Screen.Sharing -> ShareScreen()
                            Screen.Settings -> SettingsScreen()
                            Screen.Help -> HelpScreen()
                        }
                    }
                }
                if (Nav.stack.last() != Screen.TaskList) TaskBar()
            }
            SnackbarHost(Ui.bar, Modifier.align(Alignment.BottomCenter).imePadding().padding(bottom = 60.dp))
        }
    }
    Dial.to?.let { name ->
        AlertDialog({}, title = { Text("Conectando con $name") }, confirmButton = {}, dismissButton = { TextButton(Dial::stop) { Text("Cancelar") } },
            text = { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(30.dp), strokeWidth = 3.dp); Text("Si es la primera vez, mira la pantalla del equipo: marca «Permitir siempre» y acepta. Si el aviso sale dos veces, acepta las dos.", Modifier.padding(start = 18.dp)) } })
    }
    Dialogs(); OfferDialog(); InboxDialog()
}

/** Comprueba que el equipo sigue conectado antes de enseñar una función suya. */
@Composable fun ToolScreen(id: String, tool: Tool) {
    val d = Hub.saved.firstOrNull { it.id == id }; val l = Hub.links[id]
    if (d == null) { LaunchedEffect(Unit) { Nav.home() }; return }
    if (l == null) {
        Page(tool.title, d.name) { Empty(Icons.Rounded.LinkOff, "${d.name} está desconectado", if (d.usb) "Conecta el cable USB para continuar." else "Conéctalo para usar esta función.") { Big("Conectar", Icons.Rounded.Link) { Dial.device(d, false) } } }
        return
    }
    key(l) {
        when (tool) {
            Tool.TIME -> TimeScreen(d, l); Tool.INSTALL -> InstallScreen(d, l); Tool.APPS -> AppsScreen(d, l); Tool.FILES -> FilesScreen(d, l)
            Tool.REMOTE -> RemoteScreen(d, l); Tool.SCREEN -> MirrorScreen(d, l); Tool.DOWNLOAD -> DownloadScreen(d, l)
            Tool.TOOLS -> ToolsScreen(d, l); Tool.INFO -> InfoScreen(d, l); Tool.TERMINAL -> TerminalScreen(d, l)
        }
    }
}

@Composable private fun TaskBar() {
    val t = Tasks.all.lastOrNull { it.state == St.RUNNING } ?: Tasks.all.firstOrNull { it.active } ?: return
    val n = Tasks.active.size
    Surface(color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
        Column(Modifier.fillMaxWidth().clickable { Nav.go(Screen.TaskList) }.padding(horizontal = 20.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (n > 1) "${t.title} (y ${n - 1} más)" else t.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                Text(percent(t) ?: "Ver", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(6.dp)); Progress(t)
        }
    }
}

fun percent(t: Task) = if (t.total > 0 && t.state == St.RUNNING) "${(t.done * 100 / t.total).coerceIn(0, 100)} %" else null

@Composable fun Progress(t: Task) = if (t.total > 0 && t.state == St.RUNNING && t.done < t.total) LinearProgressIndicator({ (t.done.toFloat() / t.total).coerceIn(0f, 1f) }, Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())

@Composable fun TasksScreen() = Page("Tareas", actions = { if (Tasks.all.any { !it.active }) TextButton({ Tasks.all.removeAll { !it.active } }) { Text("Limpiar") } }) {
    if (Tasks.all.isEmpty()) Empty(Icons.Rounded.TaskAlt, "No hay tareas", "Aquí verás el avance de instalaciones, copias y descargas.")
    else androidx.compose.foundation.lazy.LazyColumn(contentPadding = pagePad, verticalArrangement = gap) {
        items(Tasks.all.size) { i -> val t = Tasks.all[i]
            Box1 {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(t.where, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    when (t.state) {
                        St.DONE -> Icon(Icons.Rounded.CheckCircle, "Terminada", tint = good)
                        St.FAILED -> Icon(Icons.Rounded.Error, "Falló", tint = MaterialTheme.colorScheme.error)
                        St.CANCELLED -> Icon(Icons.Rounded.Cancel, "Cancelada", tint = MaterialTheme.colorScheme.outline)
                        else -> IconButton(t::cancel) { Icon(Icons.Rounded.Close, "Cancelar ${t.title}") }
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (t.active) { Progress(t); Spacer(Modifier.height(8.dp)) }
                Note(listOfNotNull(t.note.ifBlank { null }, if (t.state == St.RUNNING && t.total > 0) "${size(t.done)} de ${size(t.total)}" else null, if (t.speed > 0) "${size(t.speed)}/s" else null).joinToString(" · "), if (t.state == St.FAILED) false else null)
                val after = t.after
                if (t.state == St.FAILED || t.state == St.CANCELLED || (after != null && t.state == St.DONE)) Row(Modifier.padding(top = 10.dp)) {
                    if (after != null && t.state == St.DONE) Soft(after.first, Icons.AutoMirrored.Rounded.OpenInNew) { after.second() } else Soft("Reintentar", Icons.Rounded.Refresh, onClick = t::start)
                }
            }
        }
    }
}

// ——— Archivos que llegan de otras apps o del selector

object Inbox {
    var files by mutableStateOf<List<File>>(emptyList())
    var link by mutableStateOf<String?>(null)
    var text by mutableStateOf<String?>(null)
    fun take(uris: List<Uri>) { Ui.act { files = grab(uris) } }
}

/** Copia lo elegido a la zona temporal: los permisos del selector caducan antes que una transferencia larga. */
suspend fun grab(uris: List<Uri>): List<File> = withContext(Dispatchers.IO) {
    uris.map { u ->
        val r = App.it.contentResolver
        val name = runCatching { r.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull() ?: u.lastPathSegment ?: "archivo"
        App.temp(safeName(name)).also { f -> (r.openInputStream(u) ?: throw java.io.IOException("No se pudo leer $name")).use { i -> f.outputStream().use { i.copyTo(it) } } }
    }
}

val APPS = setOf("apk", "apks", "xapk", "apkm")
fun File.isApp() = extension.lowercase() in APPS

/** Abre el selector de archivos del teléfono y entrega copias listas para usar. */
@Composable fun rememberPicker(busy: MutableState<Boolean>, on: (List<File>) -> Unit): () -> Unit {
    val p = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { u -> if (u.isNotEmpty()) Ui.act(busy = busy) { on(grab(u)) } }
    return { runCatching { p.launch(arrayOf("*/*")) }.onFailure { Ui.say("Este teléfono no tiene selector de archivos") } }
}

@Composable private fun InboxDialog() {
    Inbox.link?.let { u ->
        val on = Hub.saved.filter { Hub.links[it.id] != null }
        AlertDialog({ Inbox.link = null }, title = { Text("Descargar desde un enlace") }, confirmButton = {}, dismissButton = { TextButton({ Inbox.link = null }) { Text("Cancelar") } }, text = { Column(verticalArrangement = gap) {
            Text(u, maxLines = 3, overflow = TextOverflow.Ellipsis)
            on.forEach { d -> Soft("Usar con ${d.name}", Icons.Rounded.CloudDownload, Modifier.fillMaxWidth()) { Inbox.link = null; Inbox.text = u; Nav.go(Screen.On(d.id, Tool.DOWNLOAD)) } }
            if (on.isEmpty()) Text("Conecta primero el equipo donde quieres instalarla y vuelve a compartir el enlace.")
        } } )
    }
    val fs = Inbox.files
    if (fs.isEmpty()) return
    val on = Hub.saved.filter { Hub.links[it.id] != null }
    AlertDialog({ Inbox.files = emptyList() }, title = { Text(if (fs.size == 1) fs[0].name else "${fs.size} archivos") }, confirmButton = {}, dismissButton = { TextButton({ Inbox.files = emptyList() }) { Text("Cancelar") } }, text = {
        Column(verticalArrangement = gap) {
            on.forEach { d ->
                if (fs.all { it.isApp() }) Soft("Instalar en ${d.name}", Icons.Rounded.InstallMobile, Modifier.fillMaxWidth()) { Inbox.files = emptyList(); fs.forEach { installOn(d, it) } }
                Soft("Copiar a ${d.name}", Icons.Rounded.Folder, Modifier.fillMaxWidth()) { Inbox.files = emptyList(); copyTo(d, fs) }
            }
            if (on.isEmpty()) Text("Conecta un equipo para instalar o copiar por ADB.")
            Soft("Enviar por la red local", Icons.Rounded.Wifi, Modifier.fillMaxWidth()) { Inbox.files = emptyList(); Outbox.files = fs; Nav.go(Screen.Sharing) }
        }
    })
}

fun installOn(d: Device, f: File, grant: Boolean = false) {
    Tasks.run("Instalar ${f.nameWithoutExtension}", d.name, d.id) { with(Apps) { install(Hub.links[d.id] ?: throw java.io.IOException("${d.name} está desconectado"), d, f, grant) } }
}

fun copyTo(d: Device, fs: List<File>, dir: String = "/sdcard/Download") {
    Tasks.run(if (fs.size == 1) fs[0].name else "${fs.size} archivos", "A ${d.name}", d.id) {
        val l = Hub.links[d.id] ?: throw java.io.IOException("${d.name} está desconectado")
        l.sh("mkdir -p ${q(dir)}")
        transfer(Phone, fs.map { Item(it.name, it.path, it.isDirectory, it.length(), it.lastModified()) }, Remote(l, d.id), dir, false) + " en Download"
    }
}

@Composable private fun OfferDialog() {
    val o = Share.offers.firstOrNull() ?: return
    AlertDialog({}, title = { Text("${o.from} quiere enviarte ${if (o.text != null) "un texto" else if (o.files.size == 1) "un archivo" else "${o.files.size} archivos"}") },
        text = { Text(o.text?.take(500) ?: (o.files.take(6).joinToString("\n") { "${it.first}  ${size(it.second)}" } + if (o.files.size > 6) "\n…y ${o.files.size - 6} más" else "")) },
        dismissButton = { TextButton({ o.answer.complete(false) }) { Text("Rechazar") } }, confirmButton = { Button({ o.answer.complete(true) }) { Text("Aceptar") } })
}

// ——— Acceso a los archivos del teléfono

fun canFiles() = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager() else App.it.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == 0

@Composable fun rememberFileAccess(): Pair<Boolean, () -> Unit> {
    var ok by remember { mutableStateOf(canFiles()) }
    val c = LocalContext.current
    val old = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { ok = canFiles() }
    val page = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { ok = canFiles() }
    return ok to {
        if (Build.VERSION.SDK_INT < 30) old.launch(arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE, android.Manifest.permission.WRITE_EXTERNAL_STORAGE))
        else runCatching { page.launch(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${c.packageName}"))) }.onFailure { page.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
    }
}

/** Abre un archivo con la app que elija la persona. */
fun openFile(f: File) {
    android.media.MediaScannerConnection.scanFile(App.it, arrayOf(f.path), null) { _, uri ->
        App.scope.launch {
            runCatching { App.it.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri!!, Share.mime(f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure { Ui.say("No hay ninguna app para abrir ${f.name}") }
        }
    }
}

fun copyText(t: String, label: String = "Copiado") {
    App.it.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("ADM", t)); Ui.say(label)
}
