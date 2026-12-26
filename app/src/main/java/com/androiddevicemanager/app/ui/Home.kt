package com.androiddevicemanager.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.androiddevicemanager.app.*
import com.androiddevicemanager.app.adb.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

fun Kind.icon() = when (this) { Kind.PHONE, Kind.UNKNOWN -> Icons.Rounded.Smartphone; Kind.TABLET -> Icons.Rounded.TabletAndroid; Kind.BOX -> Icons.Rounded.Dns; else -> Icons.Rounded.Tv }

@Composable fun HomeScreen() = Box {
    Page("Mis dispositivos", back = false, actions = {
        IconButton({ Nav.go(Screen.Sharing) }) { Icon(Icons.Rounded.SwapVert, "Compartir por la red local") }
        IconButton({ Nav.go(Screen.TaskList) }) { BadgedBox({ if (Tasks.active.isNotEmpty()) Badge { Text("${Tasks.active.size}") } }) { Icon(Icons.Rounded.TaskAlt, "Tareas") } }
        IconButton({ Nav.go(Screen.Settings) }) { Icon(Icons.Rounded.Settings, "Ajustes") }
    }) {
        val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
        val near = Hub.found.filter { n -> Hub.saved.none { it.host == n.host || (with(Hub) { n.of(it) } && Hub.links[it.id] == null) } && n.host != Hub.localIp() }
        LazyVerticalGrid(GridCells.Adaptive(320.dp), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 100.dp), horizontalArrangement = gap, verticalArrangement = gap) {
            items(Hub.usb.filter { u -> Hub.links.values.none { it.usb && it.key == u.deviceName } }, { "u${it.deviceName}" }, { GridItemSpan(maxLineSpan) }) { u ->
                Box1(color = MaterialTheme.colorScheme.primaryContainer) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Usb, null); Column(Modifier.weight(1f).padding(horizontal = 14.dp)) { Text(u.productName ?: "Equipo Android", style = MaterialTheme.typography.titleMedium); Text("Conectado por cable USB", style = MaterialTheme.typography.bodySmall) }
                        Button({ Dial.run(u.productName ?: "el equipo USB") { Hub.connectUsb(u) } }) { Text("Conectar") }
                    }
                }
            }
            if (Hub.saved.isEmpty()) item(span = full) {
                Empty(Icons.Rounded.Tv, "Añade tu primer equipo", "Conecta un Android TV, Onn, Fire TV, TV Box, teléfono o tablet por Wi-Fi o por cable USB.") {
                    Big("Añadir equipo", Icons.Rounded.Add, Modifier.widthIn(max = 360.dp)) { Nav.go(Screen.Add) }
                    TextButton({ Nav.go(Screen.Help) }) { Text("Cómo activar la depuración ADB") }
                }
            }
            items(Hub.saved, { it.id }) { DeviceCard(it) }
            if (near.isNotEmpty()) item(span = full) { Heading("Encontrados en tu red") }
            items(near, { "n${it.host}:${it.port}" }) { n ->
                Box1(onClick = { Dial.run("${n.host}:${n.port}") { Hub.connect(n.host, n.port) } }) { Row(verticalAlignment = Alignment.CenterVertically) { Badge1(Icons.Rounded.Wifi); Column(Modifier.padding(start = 14.dp)) { Text(n.host, style = MaterialTheme.typography.titleMedium); Note("Puerto ${n.port}. Toca para conectar") } } }
            }
        }
    }
    if (Hub.saved.isNotEmpty()) ExtendedFloatingActionButton({ Nav.go(Screen.Add) }, Modifier.align(Alignment.BottomEnd).padding(20.dp), containerColor = MaterialTheme.colorScheme.primary) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(8.dp)); Text("Añadir") }
}

@Composable fun Status(d: Device) {
    val l = Hub.links[d.id]; val c = when { l == null -> MaterialTheme.colorScheme.outline; l.online -> good; else -> warn }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(c)); Text(when { l == null -> "Sin conectar"; l.online -> "Conectado"; else -> "Reconectando" }, Modifier.padding(start = 7.dp), color = if (l == null) MaterialTheme.colorScheme.onSurfaceVariant else c, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable private fun DeviceCard(d: Device) = Box1(onClick = { Dial.device(d) }) {
    var menu by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Badge1(d.kind.icon(), size = 50.dp)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp), Arrangement.spacedBy(3.dp)) {
            Text(d.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${d.where} · Android ${d.android}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Status(d)
        }
        Box {
            IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, "Opciones de ${d.name}") }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("Cambiar nombre") }, { menu = false; Ui.prompt = Prompt("Cambiar nombre", "Nombre", d.name, "Guardar") { Hub.rename(d, it) } })
                if (Hub.links[d.id] != null) DropdownMenuItem({ Text("Desconectar") }, { menu = false; Hub.disconnect(d.id) })
                DropdownMenuItem({ Text("Olvidar", color = MaterialTheme.colorScheme.error) }, { menu = false; Ui.ask("¿Olvidar ${d.name}?", "Se quita de esta lista. En el equipo no cambia nada.", "Olvidar", true) { Hub.forget(d) } })
            }
        }
    }
}

@Composable fun DeviceScreen(id: String) {
    val d = Hub.saved.firstOrNull { it.id == id }
    if (d == null) { LaunchedEffect(Unit) { Nav.home() }; return }
    Page(d.name, "${d.where} · ${d.kind.label}", actions = {
        if (Hub.links[id] != null) TextButton({ Hub.disconnect(id); Nav.home() }) { Text("Desconectar") }
    }) {
        LazyVerticalGrid(GridCells.Adaptive(156.dp), contentPadding = pagePad, horizontalArrangement = gap, verticalArrangement = gap) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.padding(start = 6.dp, end = 6.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Status(d); Text("  ·  Android ${d.android}  ·  ${d.maker} ${d.model}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (Hub.links[id] == null) item(span = { GridItemSpan(maxLineSpan) }) { Big("Conectar", Icons.Rounded.Link) { Dial.device(d, false) } }
            items(Tool.entries) { t ->
                Box1(Modifier.heightIn(min = 132.dp), { Nav.go(Screen.On(id, t)) }) {
                    Badge1(t.icon); Spacer(Modifier.height(12.dp))
                    Text(t.title, style = MaterialTheme.typography.titleMedium)
                    Text(t.hint, minLines = 2, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

private fun ip(s: String) = Regex("""\d{1,3}(\.\d{1,3}){3}""").matches(s) && s.split('.').all { it.toInt() < 256 }
private fun host(s: String) = ip(s) || (s.any { it.isLetter() } && Regex("[A-Za-z0-9.-]+").matches(s))

@Composable fun AddScreen() = Page("Conectar un equipo") {
    val own = remember { Hub.localIp() }
    var h by rememberSaveable { mutableStateOf(own?.substringBeforeLast('.')?.plus(".") ?: "") }
    var p by rememberSaveable { mutableStateOf("5555") }
    var job by remember { mutableStateOf<Job?>(null) }; var step by remember { mutableFloatStateOf(0f) }
    var results by remember { mutableStateOf<List<Pair<String, Int>>?>(null) }
    fun go(host: String, port: Int) = Dial.run("$host:$port") { Hub.connect(host, port) }
    DisposableEffect(Unit) { onDispose { job?.cancel() } }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(pagePad), gap) {
        Heading("Por Wi-Fi")
        Box1 {
            Column(verticalArrangement = gap) {
                Field(h, { v -> v.trim().let { if (it.matches(Regex(".+:\\d+"))) { h = it.substringBeforeLast(':'); p = it.substringAfterLast(':') } else h = it } }, "Dirección IP del equipo", type = KeyboardType.Uri)
                Field(p, { p = it.filter(Char::isDigit).take(5) }, "Puerto", type = KeyboardType.Number)
                Big("Conectar", Icons.Rounded.Link, enabled = host(h) && (p.toIntOrNull() ?: 0) in 1..65535) { go(h, p.toInt()) }
                if (own == null) Note("Este teléfono no está en una red Wi-Fi.", false, Icons.Rounded.WifiOff)
            }
        }
        Group {
            Line(Icons.Rounded.WifiFind, if (job != null) "Buscando… ${(step * 100).toInt()} %" else "Buscar en mi red", if (job != null) "Toca para detener" else "Encuentra equipos con el puerto ${p.ifBlank { "5555" }} abierto") {
                if (job != null) { job?.cancel(); job = null } else { results = null; step = 0f; job = Ui.act { try { results = Hub.scan(listOf(p.toIntOrNull() ?: 5555).distinct()) { step = it } } finally { job = null } } }
            }
            results?.let { r ->
                if (r.isEmpty()) Text("No apareció ninguno. Comprueba que la depuración ADB esté activada y que los dos usen la misma red.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                r.forEach { (a, b) -> Line(Icons.Rounded.Tv, a, Hub.saved.firstOrNull { it.host == a }?.name ?: "Puerto $b") { go(a, b) } }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Line(Icons.Rounded.Password, "Emparejar con código", "Depuración inalámbrica, Android 11 o posterior") { Nav.go(Screen.Pair(if (ip(h)) h else "")) }
        }
        Heading("Por cable USB")
        Box1 {
            if (Hub.usb.isEmpty()) Note("Conecta el equipo a este teléfono con un cable de datos o un adaptador OTG y activa en él la depuración USB. Aparecerá aquí.", icon = Icons.Rounded.Usb)
            Hub.usb.forEach { u -> Big("Conectar ${u.productName ?: "equipo USB"}", Icons.Rounded.Usb) { Dial.run(u.productName ?: "el equipo USB") { Hub.connectUsb(u) } } }
        }
        Group { Line(Icons.Rounded.HelpOutline, "Cómo activar la depuración ADB", "Pasos para cada tipo de equipo") { Nav.go(Screen.Help) } }
    }
}

@Composable fun PairScreen(s: Screen.Pair) = Page("Emparejar con código") {
    var h by rememberSaveable { mutableStateOf(s.host) }; var p by rememberSaveable { mutableStateOf(s.port) }
    var code by remember { mutableStateOf("") } // el código no se guarda nunca
    val busy = remember { mutableStateOf(false) }
    val near = Hub.pairing
    LaunchedEffect(near) { near.singleOrNull()?.let { if (h.isBlank() || h == it.host) { h = it.host; p = it.port.toString() } } }
    fun go() { Ui.act(busy = busy) {
        Hub.pair(h, p.toInt(), code); code = ""
        Ui.say("Emparejado. Buscando el puerto de conexión…")
        repeat(12) { Hub.found.firstOrNull { it.host == h }?.let { n -> Dial.run("$h:${n.port}") { Hub.connect(h, n.port) }; return@act }; delay(500) }
        Nav.back(); Ui.say("Emparejado. Escribe ahora la IP y el puerto que muestra la pantalla «Depuración inalámbrica».")
    } }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(pagePad), gap) {
        Box1 { Column(verticalArrangement = gap) {
            Text("En el equipo que quieres controlar", style = MaterialTheme.typography.titleMedium)
            Text("1. Abre Opciones de desarrollador y activa «Depuración inalámbrica».\n2. Entra en ella y elige «Vincular dispositivo con código de sincronización».\n3. Deja esa ventana abierta y copia aquí lo que muestra.")
        } }
        near.forEach { n -> Group { Line(Icons.Rounded.WifiFind, "Detectado: ${n.host}", "Puerto ${n.port}. Toca para usarlo") { h = n.host; p = n.port.toString() } } }
        Box1 { Column(verticalArrangement = gap) {
            Field(code, { code = it.filter(Char::isDigit).take(6) }, "Código de 6 cifras", type = KeyboardType.Number)
            Field(h, { h = it.trim() }, "Dirección IP", type = KeyboardType.Uri)
            Field(p, { p = it.filter(Char::isDigit).take(5) }, "Puerto de emparejamiento", type = KeyboardType.Number)
            Big("Emparejar y conectar", Icons.Rounded.Link, enabled = code.length == 6 && host(h) && p.isNotBlank(), busy = busy.value, onClick = ::go)
        } }
        Note("El puerto de emparejamiento es distinto del puerto de conexión y cambia cada vez.")
    }
}

@Composable fun HelpScreen() = Page("Activar la depuración ADB") {
    LazyColumn(contentPadding = pagePad, verticalArrangement = gap) {
        listOf(
            "Android TV, Google TV y Onn" to "1. Ajustes > Sistema > Información.\n2. Pulsa 7 veces sobre «Compilación del SO de Android TV».\n3. Vuelve a Sistema > Opciones de desarrollador.\n4. Activa «Depuración USB» (en algunos, también «Depuración inalámbrica»).\n5. La IP está en Ajustes > Red e Internet. Puerto: 5555.",
            "Fire TV" to "1. Configuración > Mi Fire TV > Acerca de.\n2. Pulsa 7 veces sobre el nombre del equipo.\n3. Vuelve y entra en Opciones para desarrolladores.\n4. Activa «Depuración ADB».\n5. La IP está en Acerca de > Red. Puerto: 5555.",
            "TV Box Android" to "1. Ajustes > Información > pulsa 7 veces «Número de compilación».\n2. Opciones de desarrollador > «Depuración USB».\n3. Muchos traen ADB por red ya activo en el puerto 5555.",
            "Teléfonos y tablets, Android 11 o posterior" to "1. Ajustes > Acerca del teléfono > Información de software (Samsung) > pulsa 7 veces «Número de compilación».\n2. Opciones de desarrollador > «Depuración inalámbrica».\n3. Usa «Emparejar con código» en esta app.",
            "Por cable USB" to "1. Activa «Depuración USB» en el equipo que quieres controlar.\n2. Une los dos con un cable de datos; este teléfono necesita admitir OTG.\n3. Acepta los avisos en las dos pantallas.",
            "Si no conecta" to "Los dos equipos deben estar en la misma red Wi-Fi, no en la de invitados. Al conectar por primera vez, acepta el aviso en la pantalla del equipo. Si no aparece, apaga y enciende la depuración.",
        ).let { l -> items(l.size) { i -> Box1 { Text(l[i].first, style = MaterialTheme.typography.titleMedium); Spacer(Modifier.height(8.dp)); Text(l[i].second, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge) } } }
    }
}
