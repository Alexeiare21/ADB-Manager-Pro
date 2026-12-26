package com.androiddevicemanager.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.androiddevicemanager.app.*
import com.androiddevicemanager.app.adb.*
import com.androiddevicemanager.app.net.size
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun stamp() = SimpleDateFormat("yyyy-MM-dd HH-mm-ss", Locale.US).format(Date())

@Composable fun ToolsScreen(d: Device, l: Link) = Page("Herramientas", d.name) {
    var anim by remember { mutableStateOf("") }; var dns by remember { mutableStateOf("") }; var dens by remember { mutableStateOf("") }; var res by remember { mutableStateOf("") }; var turn by remember { mutableIntStateOf(0) }
    LaunchedEffect(turn) { runCatching {
        anim = l.sh("settings get global animator_duration_scale").out.trim().toFloatOrNull()?.let { if (it == 0f) "0" else if (it <= .5f) "0.5" else "1" } ?: "1"
        dns = if (l.sh("settings get global private_dns_mode").out.trim() == "hostname") l.sh("settings get global private_dns_specifier").out.trim() else ""
        fun es(s: String) = s.trim().replace(Regex("Physical (density|size):"), "De fábrica:").replace(Regex("Override (density|size):"), "Ahora:")
        dens = es(l.sh("wm density").out); res = es(l.sh("wm size").out)
    } }
    /** Orden que debe salir bien; si el equipo contesta con un error, se muestra. */
    suspend fun run(c: String) { val r = l.sh(c, 60_000); if (!r.ok || Regex("Exception|Error:|not found", RegexOption.IGNORE_CASE).containsMatchIn(r.all)) throw IOException(r.all.lineSequence().firstOrNull { it.isNotBlank() }?.take(200) ?: "El equipo rechazó la orden") }
    fun open(a: String) = Ui.act("Abierto en ${d.name}") { run("am start -a $a") }
    fun power(t: String, text: String, cmd: String) = Ui.ask("¿$t ${d.name}?", text, t, true) { Ui.act { runCatching { l.sh(cmd, 5000) }; Hub.disconnect(d.id); Nav.home(); Ui.say("Orden enviada a ${d.name}") } }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(pagePad), gap) {
        Group("Encendido") {
            Line(Icons.Rounded.Bedtime, "Suspender", "Apaga la pantalla") { Ui.act("Suspendido") { run("input keyevent 223") } }
            Line(Icons.Rounded.WbSunny, "Despertar", "Enciende la pantalla") { Ui.act("Encendido") { run("input keyevent 224") } }
            Line(Icons.Rounded.RestartAlt, "Reiniciar", danger = true) { power("Reiniciar", "Se cerrará todo y se cortará la conexión un par de minutos.", "reboot") }
            Line(Icons.Rounded.PowerSettingsNew, "Apagar", danger = true) { power("Apagar", "Tendrás que encenderlo a mano.", "reboot -p") }
            Line(Icons.Rounded.Healing, "Reiniciar en recuperación", "Menú de recuperación del fabricante", danger = true) { power("Reiniciar en recuperación", "Necesitarás el mando o los botones del equipo para salir. No borra nada por sí solo.", "reboot recovery") }
            Line(Icons.Rounded.DeveloperBoard, "Reiniciar en bootloader", "Solo para usuarios avanzados", danger = true) { power("Reiniciar en bootloader", "El equipo quedará en modo de arranque hasta que lo reinicies a mano.", "reboot bootloader") }
        }
        Group("Pantalla") {
            Line(Icons.Rounded.PhotoCamera, "Captura de pantalla", "Se guarda en este teléfono") { Tasks.run("Captura de ${d.name}", "A este teléfono", d.id) {
                val b = l.raw("screencap -p"); if (b.size < 100 || b[1] != 'P'.code.toByte()) throw IOException("El equipo no entregó la imagen")
                val f = File(Store.folder("Capturas"), "${safeName(d.name)} ${stamp()}.png"); f.writeBytes(b); after = "Ver" to { openFile(f) }; openFile(f); "Guardada: ${f.name}" } }
            Line(Icons.Rounded.Videocam, "Grabar pantalla", "Elige la duración", end = {})
            Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp)) { listOf(15, 60, 180).forEach { s -> Soft(if (s < 60) "$s s" else "${s / 60} min") {
                Tasks.run("Grabar ${d.name}", "Vídeo de ${if (s < 60) "$s segundos" else "${s / 60} min"}", "rec${d.id}") {
                    val r = "/sdcard/adm-${System.currentTimeMillis()}.mp4"; note = "Grabando"
                    try { val o = l.sh("screenrecord --time-limit $s $r", s * 1000L + 25_000); if (!o.ok) throw IOException("Este equipo no permite grabar la pantalla. ${o.all.take(120)}"); note = "Copiando"; val f = File(Store.folder("Capturas"), "${safeName(d.name)} ${stamp()}.mp4"); l.pull(r, f, ::add); Phone.scan(f); after = "Ver" to { openFile(f) }; "Guardada: ${f.name}" }
                    finally { App.scope.launch { runCatching { l.sh("rm -f $r") } } }
                }; Ui.say("Grabando. Mira el avance abajo.") } } }
            Line(Icons.Rounded.FormatSize, "Tamaño de los elementos", dens.lineSequence().joinToString(", ").ifBlank { null }) { Ui.prompt = Prompt("Densidad de ${d.name}", "Entre 100 y 640", Regex("\\d+").findAll(dens).lastOrNull()?.value.orEmpty(), "Aplicar") { v -> val n = v.toIntOrNull(); if (n == null || n !in 100..640) Ui.say("Escribe un número entre 100 y 640") else Ui.act("Aplicado") { run("wm density $n"); turn++ } } }
            Line(Icons.Rounded.AspectRatio, "Resolución", res.lineSequence().joinToString(", ").ifBlank { null }) { Ui.prompt = Prompt("Resolución de ${d.name}", "Ancho x alto, por ejemplo 1280x720", Regex("\\d+x\\d+").findAll(res).lastOrNull()?.value.orEmpty(), "Aplicar") { v -> val m = Regex("(\\d{3,4})\\s*[xX×]\\s*(\\d{3,4})").matchEntire(v); if (m == null) Ui.say("Escríbelo como 1280x720") else Ui.ask("¿Cambiar la resolución?", "Si ${d.name} se ve mal, vuelve aquí y pulsa «Restaurar pantalla».", "Cambiar", true) { Ui.act("Aplicada") { run("wm size ${m.groupValues[1]}x${m.groupValues[2]}"); turn++ } } } }
            Line(Icons.Rounded.SettingsBackupRestore, "Restaurar pantalla", "Densidad y resolución de fábrica") { Ui.act("Restaurada") { run("wm size reset"); run("wm density reset"); turn++ } }
        }
        Group("Rendimiento") {
            Line(Icons.Rounded.CleaningServices, "Liberar caché de las apps", "No borra cuentas ni ajustes") { Ui.act { suspend fun free() = l.sh("df -k /data").out.lineSequence().last { it.isNotBlank() }.split(Regex("\\s+")).getOrNull(3)?.toLongOrNull() ?: 0L
                val a = free(); l.sh("pm trim-caches 999999999999", 120_000); Ui.say("Caché liberada: ${size(((free() - a) * 1024).coerceAtLeast(0))}") } }
            Line(Icons.Rounded.LayersClear, "Cerrar apps en segundo plano") { Ui.act("Cerradas") { run("am kill-all") } }
            Line(Icons.Rounded.Animation, "Animaciones", "Reducirlas hace que todo parezca más rápido", end = {})
            Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp)) { Pick(listOf("0" to "Sin animación", "0.5" to "Rápidas", "1" to "Normales"), anim) { v -> Ui.act { listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale").forEach { run("settings put global $it $v") }; turn++ } } }
        }
        Group("Red") {
            if (l.usb) Line(Icons.Rounded.Wifi, "Pasar de cable a Wi-Fi", "Activa ADB por red en el puerto 5555") { Dial.run("${d.name} por Wi-Fi") {
                val ip = Regex("inet (\\d+\\.\\d+\\.\\d+\\.\\d+)").findAll(l.sh("ip -4 addr show scope global").out).map { it.groupValues[1] }.firstOrNull() ?: throw IOException("${d.name} no está conectado a una red Wi-Fi")
                using({ l.kadb.open("tcpip:5555") }) { it.source.readUtf8() }; delay(2500); Hub.connect(ip, 5555) } }
            Line(Icons.Rounded.Dns, "DNS privado", if (dns.isBlank()) "Desactivado o automático (Android 9 o posterior)" else dns, end = {})
            Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp)) { Pick(listOf("" to "Automático", "dns.adguard-dns.com" to "AdGuard", "one.one.one.one" to "Cloudflare", "dns.google" to "Google"), dns) { v -> Ui.act("DNS cambiado") { if (v.isBlank()) run("settings put global private_dns_mode opportunistic") else { run("settings put global private_dns_specifier $v"); run("settings put global private_dns_mode hostname") }; turn++ } } }
            Line(Icons.Rounded.Link, "Abrir un enlace en el equipo") { Ui.prompt = Prompt("Abrir en ${d.name}", "Enlace", "https://", "Abrir") { v -> Ui.act("Enviado a ${d.name}") { run("am start -a android.intent.action.VIEW -d ${q(v)}") } } }
        }
        Group("Abrir ajustes en ${d.name}") {
            Line(Icons.Rounded.Settings, "Ajustes") { open("android.settings.SETTINGS") }
            Line(Icons.Rounded.Wifi, "Wi-Fi") { open("android.settings.WIFI_SETTINGS") }
            Line(Icons.Rounded.Apps, "Aplicaciones") { open("android.settings.APPLICATION_SETTINGS") }
            Line(Icons.Rounded.DeveloperMode, "Opciones de desarrollador") { open("android.settings.APPLICATION_DEVELOPMENT_SETTINGS") }
        }
        Group("Diagnóstico") {
            Line(Icons.Rounded.Description, "Guardar registro del sistema", "Logcat en un archivo de texto") { Tasks.run("Registro de ${d.name}", "A este teléfono", d.id) { note = "Leyendo"; val b = l.raw("logcat -d -v threadtime", 120_000); val f = File(Store.folder("Registros"), "${safeName(d.name)} ${stamp()}.txt"); f.writeBytes(b); after = "Abrir" to { openFile(f) }; "Guardado: ${f.name} (${size(f.length())})" } }
        }
    }
}

private suspend fun facts(l: Link): List<Pair<String, List<Pair<String, String>>>> = coroutineScope {
    val p = Regex("\\[(.+?)]: \\[(.*?)]").findAll(l.sh("getprop").out).associate { it.groupValues[1] to it.groupValues[2] }
    val mem = l.sh("cat /proc/meminfo").out.lineSequence().associate { it.substringBefore(':') to (Regex("\\d+").find(it.substringAfter(':'))?.value?.toLongOrNull() ?: 0L) * 1024 }
    val df = l.sh("df -k /data").out.trim().lines().last().split(Regex("\\s+")); val up = l.sh("cat /proc/uptime").out.substringBefore('.').trim().toLongOrNull()
    val bat = l.sh("dumpsys battery").out; fun b(k: String) = Regex("(?m)^\\s*$k: (.+)$").find(bat)?.groupValues?.get(1)?.trim()
    val ip = l.sh("ip -4 addr show scope global").out; val wm = l.sh("wm size").out.trim().substringAfterLast(": ") to l.sh("wm density").out.trim().substringAfterLast(": ")
    val temp = l.sh("cat /sys/class/thermal/thermal_zone0/temp").takeIf { it.ok }?.out?.trim()?.toFloatOrNull()?.let { if (it > 1000) it / 1000 else it }?.takeIf { it in 1f..150f }
    fun row(k: String, v: String?) = v?.takeIf { it.isNotBlank() }?.let { k to it }
    listOf(
        "Ahora" to listOfNotNull(
            row("Memoria libre", mem["MemAvailable"]?.takeIf { it > 0 }?.let { "${size(it)} de ${size(mem["MemTotal"] ?: 0)}" }),
            row("Espacio libre", df.getOrNull(3)?.toLongOrNull()?.let { "${size(it * 1024)} de ${size((df[1].toLongOrNull() ?: 0) * 1024)}" }),
            row("Temperatura", temp?.let { "%.0f °C".format(it) }), row("Encendido desde hace", up?.let { "${it / 86400} d ${it % 86400 / 3600} h ${it % 3600 / 60} min" }),
            row("Batería", b("level")?.takeIf { b("present") != "false" }?.let { v -> "$v %" + (b("temperature")?.toFloatOrNull()?.let { ", %.1f °C".format(it / 10) } ?: "") })),
        "Equipo" to listOfNotNull(row("Fabricante", p["ro.product.manufacturer"]), row("Modelo", p["ro.product.model"]), row("Dispositivo", p["ro.product.device"]), row("Número de serie", p["ro.serialno"]),
            row("Procesador", listOfNotNull(p["ro.soc.model"], p["ro.board.platform"]).filter { it.isNotBlank() }.distinct().joinToString(", ")), row("Arquitecturas", p["ro.product.cpu.abilist"]?.replace(",", ", ")), row("Pantalla", "${wm.first}, ${wm.second} ppp")),
        "Sistema" to listOfNotNull(row("Android", p["ro.build.version.release"]), row("API", p["ro.build.version.sdk"]), row("Parche de seguridad", p["ro.build.version.security_patch"]), row("Compilación", p["ro.build.display.id"]), row("Zona horaria", p["persist.sys.timezone"])),
        "Red" to listOfNotNull(*Regex("(?m)^\\d+: (\\S+?)[:@].*?\\n\\s+inet ([\\d.]+)").findAll(ip).map { it.groupValues[1] to it.groupValues[2] }.toList().toTypedArray(), row("DNS", listOfNotNull(p["net.dns1"], p["net.dns2"]).joinToString(", "))),
    ).filter { it.second.isNotEmpty() }
}

@Composable fun InfoScreen(d: Device, l: Link) {
    var f by remember { mutableStateOf<List<Pair<String, List<Pair<String, String>>>>?>(null) }; var fail by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { while (true) { try { f = facts(l); fail = null } catch (e: java.util.concurrent.CancellationException) { throw e } catch (e: Throwable) { fail = explain(e) }; delay(5000) } }
    Page("Información", d.name, actions = { f?.let { v -> TextButton({ copyText(v.joinToString("\n\n") { (t, r) -> "$t\n" + r.joinToString("\n") { "${it.first}: ${it.second}" } }, "Información copiada") }) { Text("Copiar") } } }) {
        val v = f
        if (v == null) { if (fail != null) Empty(Icons.Rounded.ErrorOutline, "No se pudo leer", fail!!) else Loading("Leyendo la información") }
        else SelectionContainer { LazyColumn(contentPadding = pagePad, verticalArrangement = gap) {
            if (fail != null) item { Note(fail!!, false) }
            items(v.size) { i -> Column { Heading(v[i].first); Box1 { v[i].second.forEach { (k, t) -> Row(Modifier.fillMaxWidth().padding(vertical = 7.dp)) { Text(k, Modifier.weight(.8f), color = MaterialTheme.colorScheme.onSurfaceVariant); Text(t, Modifier.weight(1f)) } } } } }
        } }
    }
}

/** Órdenes que borran, reinician o cambian algo difícil de deshacer: se confirma antes. */
fun risky(c: String) = Regex("""(^|[\s;&|(])(rm|rmdir|dd|mkfs\S*|format|reboot|shutdown|wipe|fastboot|truncate|recovery)(\s|$)|pm\s+(clear|uninstall|disable\S*|hide|reset-permissions)|cmd\s+package\s+(clear|uninstall)|settings\s+delete|MASTER_CLEAR|FACTORY_RESET|svc\s+(wifi|data)\s+disable|setprop\s+persist|locksettings|>\s*/dev/block""").containsMatchIn(c)

private class Term { var out by mutableStateOf(""); var dir by mutableStateOf("/"); var job by mutableStateOf<Job?>(null); val lock = Any(); var raw = StringBuilder()
    fun put(t: String) = synchronized(lock) { raw.append(t.replace("\r\n", "\n")); if (raw.length > 200_000) raw.delete(0, raw.length - 160_000) }
    fun show() { out = synchronized(lock) { raw.toString() } } }
private val terms = HashMap<String, Term>()

@Composable fun TerminalScreen(d: Device, l: Link) {
    val t = remember { terms.getOrPut(d.id) { Term() } }; var c by rememberSaveable { mutableStateOf("") }
    var past by remember { mutableStateOf(Store.list("history")) }; var favs by remember { mutableStateOf(Store.list("favs").ifEmpty { listOf("getprop ro.product.model", "pm list packages -3", "dumpsys battery", "df -h", "top -b -n 1 -m 8", "ip addr", "logcat -d -t 100", "settings list global") }) }
    var at by remember { mutableIntStateOf(-1) }; val scroll = rememberScrollState()
    LaunchedEffect(t.out) { scroll.scrollTo(scroll.maxValue) }
    fun exec(cmd: String) {
        past = (listOf(cmd) + (past - cmd)).take(60); Store.list("history", past); at = -1; c = ""
        t.put("${t.dir} $ $cmd\n"); t.show()
        t.job = App.scope.launch {
            val tick = launch { while (true) { delay(120); t.show() } }
            try {
                // Cada orden va en su propio shell; la carpeta actual se conserva entre una y otra.
                val mark = "#adm${System.nanoTime()}:"; var tail = ""
                val r = l.sh("cd ${q(t.dir)}\n$cmd\nr=$?\necho \"$mark\$r:\$PWD\"", 24 * 3600_000L) { s -> tail += s; val i = tail.indexOf(mark); if (i >= 0) { t.put(tail.substring(0, i)); tail = tail.substring(i) } else { val keep = tail.length - mark.length; if (keep > 0) { t.put(tail.substring(0, keep)); tail = tail.substring(keep) } } }
                val i = tail.indexOf(mark)
                if (i < 0) { t.put(tail); if (r.code != 0) t.put("[código ${r.code}]\n") } else { val e = tail.substring(i + mark.length).trim(); t.dir = e.substringAfter(':').ifBlank { "/" }; if (e.substringBefore(':') != "0") t.put("[código ${e.substringBefore(':')}]\n") }
                if (synchronized(t.lock) { t.raw.lastOrNull() } != '\n') t.put("\n")
            } catch (e: kotlinx.coroutines.CancellationException) { t.put("\n^C\n") } catch (e: Throwable) { t.put("\n${explain(e)}\n") } finally { tick.cancel(); t.job = null; t.show() }
        }
    }
    fun go(x: String) { val cmd = x.trim().removePrefix("adb shell ").trim(); when { cmd.isBlank() || t.job != null -> Unit; cmd == "clear" -> { synchronized(t.lock) { t.raw.clear() }; t.show(); c = "" }; risky(cmd) -> Ui.ask("¿Ejecutar en ${d.name}?", "$cmd\n\nEsta orden puede borrar datos, apagar o cambiar el equipo.", "Ejecutar", true) { exec(cmd) }; else -> exec(cmd) } }
    Page("Terminal", d.name, actions = {
        IconButton({ copyText(t.out, "Salida copiada") }, enabled = t.out.isNotEmpty()) { Icon(Icons.Rounded.ContentCopy, "Copiar la salida") }
        IconButton({ Ui.act { val f = File(Store.folder("Registros"), "Terminal ${safeName(d.name)} ${stamp()}.txt"); f.writeText(t.out); Phone.scan(f); Ui.say("Guardado: ${f.name}") } }, enabled = t.out.isNotEmpty()) { Icon(Icons.Rounded.Save, "Guardar la salida") }
        IconButton({ go("clear") }) { Icon(Icons.Rounded.ClearAll, "Limpiar") }
    }) {
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xFF0B0E13))) {
            SelectionContainer(Modifier.verticalScroll(scroll).padding(14.dp)) { Text(t.out.ifEmpty { "Escribe una orden o elige una de abajo. No hace falta «adb shell»." }, Modifier.fillMaxWidth(), Color(0xFFD5DBE5), fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 18.sp) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp)) {
            favs.forEach { f -> InputChip(false, { c = f }, { Text(f, fontFamily = FontFamily.Monospace) }, trailingIcon = { Icon(Icons.Rounded.Close, "Quitar $f", Modifier.size(18.dp).clickable { favs = favs - f; Store.list("favs", favs) }) }) }
        }
        Row(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column { IconButton({ if (past.isNotEmpty()) { at = (at + 1).coerceAtMost(past.lastIndex); c = past[at] } }, Modifier.size(36.dp)) { Icon(Icons.Rounded.KeyboardArrowUp, "Orden anterior") }; IconButton({ at = (at - 1).coerceAtLeast(-1); c = if (at < 0) "" else past[at] }, Modifier.size(36.dp)) { Icon(Icons.Rounded.KeyboardArrowDown, "Orden siguiente") } }
            Field(c, { c = it }, t.dir, Modifier.weight(1f)) { go(c) }
            if (t.job != null) IconButton({ t.job?.cancel() }, Modifier.size(52.dp)) { Icon(Icons.Rounded.StopCircle, "Detener", tint = MaterialTheme.colorScheme.error) }
            else { IconButton({ if (c.isNotBlank()) { favs = (listOf(c.trim()) + favs).distinct(); Store.list("favs", favs); Ui.say("Añadida a los atajos") } }, Modifier.size(40.dp), c.isNotBlank()) { Icon(Icons.Rounded.StarOutline, "Guardar como atajo") }; FilledIconButton({ go(c) }, Modifier.size(50.dp), c.isNotBlank()) { Icon(Icons.AutoMirrored.Rounded.Send, "Ejecutar") } }
        }
    }
}
