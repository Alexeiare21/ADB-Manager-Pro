package com.androiddevicemanager.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.androiddevicemanager.app.adb.*
import com.androiddevicemanager.app.adb.TimeFix.Now
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

private fun show(ms: Long, zone: String, f: String) = SimpleDateFormat(f, Locale("es")).apply { timeZone = TimeZone.getTimeZone(zone.ifBlank { "UTC" }) }.format(Date(ms))
private fun gmt(z: String): String { val m = TimeZone.getTimeZone(z).getOffset(System.currentTimeMillis()) / 60000; return "GMT%s%d:%02d".format(if (m < 0) "−" else "+", abs(m) / 60, abs(m) % 60) }
private fun city(z: String) = z.substringAfterLast('/').replace('_', ' ')

@Composable fun TimeScreen(d: Device, l: Link) = Page("Fecha y hora", d.name) {
    var now by remember { mutableStateOf<Now?>(null) }; var fail by remember { mutableStateOf<String?>(null) }; var turn by remember { mutableIntStateOf(0) }
    val busy = remember { mutableStateOf(false) }; val steps = remember { mutableStateListOf<TimeFix.Step>() }; var result by remember { mutableStateOf<TimeFix.Result?>(null) }
    var zone by rememberSaveable { mutableStateOf(TimeZone.getDefault().id) }; var server by rememberSaveable { mutableStateOf(TimeFix.SERVERS[0]) }; var choose by remember { mutableStateOf(false) }
    var tick by remember { mutableLongStateOf(0) }; var noted by remember { mutableStateOf(TimeFix.noted(d.id) != null) }; var more by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(turn) { fail = null; try { if (now == null) now = TimeFix.read(l, null); now = TimeFix.read(l, TimeFix.reference()) } catch (e: java.util.concurrent.CancellationException) { throw e } catch (e: Throwable) { fail = explain(e) } }
    LaunchedEffect(Unit) { while (true) { delay(1000 - System.currentTimeMillis() % 1000); tick++ } }
    fun put() { result = null; steps.clear(); Ui.act("Hora puesta en ${d.name}", busy) { TimeFix.setZone(l, zone); now = TimeFix.setNow(l) } }
    val n = now
    Column(Modifier.verticalScroll(rememberScrollState()).padding(pagePad), gap) {
        if (n == null) { if (fail != null) Empty(Icons.Rounded.ErrorOutline, "No se pudo leer la hora", fail!!) { Big("Reintentar") { turn++ } } else Loading("Leyendo el reloj de ${d.name}"); return@Column }
        val bad = abs(n.offset) > 30; val h12 = n.h24 == "12"
        Box1 {
            Text("Reloj de ${d.name}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(remember(tick, n) { show(n.clock(), n.zone, if (h12) "h:mm:ss a" else "HH:mm:ss") }, fontSize = 44.sp, lineHeight = 52.sp, fontWeight = FontWeight.Bold)
            Text(show(n.clock(), n.zone, "EEEE, d 'de' MMMM 'de' yyyy"), style = MaterialTheme.typography.titleMedium)
            Text("${city(n.zone).ifBlank { "Sin zona horaria" }} (${gmt(n.zone.ifBlank { "UTC" })})", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            Note(if (bad) "Tiene ${TimeFix.human(n.offset)}" else if (n.checked) "La hora es correcta" else "Coincide con la hora de este teléfono", !bad, if (bad) Icons.Rounded.Warning else Icons.Rounded.CheckCircle)
            if (n.zone != zone) { Spacer(Modifier.height(4.dp)); Note("Su zona no es la elegida abajo (${city(zone)})", false, Icons.Rounded.Public) }
            if (!n.checked) { Spacer(Modifier.height(4.dp)); Note("Comparada con el reloj de este teléfono: no se pudo consultar la hora de Internet.") }
        }
        Group {
            Line(Icons.Rounded.Public, "Zona horaria: ${city(zone)}", "$zone, ${gmt(zone)}") { choose = true }
            Line(Icons.Rounded.Dns, "Servidor de hora", "Si uno falla, prueba con otro", end = {})
            Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp)) { Pick(listOf(TimeFix.SERVERS[0] to "Google", TimeFix.SERVERS[1] to "Cloudflare", TimeFix.SERVERS[2] to "NTP Pool"), server) { server = it } }
        }
        Big("Corregir fecha y hora", Icons.Rounded.AutoFixHigh, busy = busy.value) { steps.clear(); result = null; Ui.act(busy = busy) { result = TimeFix.repair(l, zone, server) { steps.add(it) }.also { now = it.now } } }
        Soft("Poner la hora ahora", Icons.Rounded.Schedule, Modifier.fillMaxWidth(), !busy.value, onClick = ::put)
        Note("«Corregir» activa la hora automática y pide la hora por Internet. «Poner la hora ahora» le pasa la hora real desde este teléfono, útil si el equipo no llega al servidor. Ninguna reinicia el equipo.")
        if (steps.isNotEmpty() || result != null) Box1 { Column(verticalArrangement = gap) {
            result?.let { r -> val g = r.verdict.good; Text(r.verdict.title, style = MaterialTheme.typography.titleLarge, color = when (g) { true -> good; false -> MaterialTheme.colorScheme.error; null -> warn }); Text(r.detail)
                if (abs(n.offset) > 30) Big("Poner la hora ahora", Icons.Rounded.Schedule, busy = busy.value, onClick = ::put) }
            steps.forEach { s -> Note(s.text, s.ok, when (s.ok) { true -> Icons.Rounded.Check; false -> Icons.Rounded.Close; null -> Icons.Rounded.HourglassEmpty }) }
        } }
        Group("¿Se vuelve a perder al apagarlo?") {
            if (!noted) Line(Icons.Rounded.PowerSettingsNew, "Comprobar después de apagar", "Anota la configuración actual para compararla") { TimeFix.note(d.id, n); noted = true }
            else {
                Text("Desenchufa ${d.name} un minuto, enciéndelo y vuelve a conectarlo. Después pulsa «Comprobar».", Modifier.padding(16.dp))
                Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), Arrangement.spacedBy(8.dp)) {
                    Soft("Comprobar", Icons.Rounded.FactCheck, enabled = !busy.value) { steps.clear(); result = null; Ui.act(busy = busy) { val r = TimeFix.persisted(l, d.id); r.steps.forEach(steps::add); result = r; now = r.now; if (r.verdict != TimeFix.Verdict.PENDING) { TimeFix.drop(d.id); noted = false } } }
                    Soft("Cancelar") { TimeFix.drop(d.id); noted = false }
                }
            }
        }
        Group {
            Line(Icons.Rounded.Tune, if (more) "Ocultar ajustes" else "Más ajustes de hora", "Formato y opciones automáticas") { more = !more }
            if (more) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Text("Formato", Modifier.weight(1f)); Pick2(listOf("12" to "12 horas", "24" to "24 horas"), n.h24) { v -> Ui.act { l.sh("settings put system time_12_24 $v"); turn++ } } }
                Toggle("Hora automática", "Recomendada: sin ella el reloj se atrasa", n.autoTime) { v -> Ui.act { l.sh("settings put global auto_time ${if (v) 1 else 0}"); turn++ } }
                Toggle("Zona automática", "Apágala si la zona vuelve sola a otra", n.autoZone) { v -> Ui.act { l.sh("settings put global auto_time_zone ${if (v) 1 else 0}"); turn++ } }
                Text("Servidor guardado: ${n.server.ifBlank { "el de fábrica" }}", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Line(Icons.Rounded.Settings, "Abrir Fecha y hora en el equipo", "En la pantalla de ${d.name}") { Ui.act("Abierto en ${d.name}") { l.sh("am start -a android.settings.DATE_SETTINGS") } }
            }
        }
    }
    if (choose) ZoneDialog(zone, { choose = false }) { zone = it; choose = false }
}

@Composable fun Pick2(o: List<Pair<String, String>>, sel: String, on: (String) -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { o.forEach { (k, t) -> FilterChip(k == sel, { on(k) }, { Text(t) }) } }

@Composable fun Toggle(title: String, text: String, on: Boolean, flip: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().clickable { flip(!on) }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.titleMedium); Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }; Switch(on, null)
}

@Composable private fun ZoneDialog(sel: String, close: () -> Unit, on: (String) -> Unit) {
    var f by remember { mutableStateOf("") }
    val all = remember { TimeZone.getAvailableIDs().filter { it.contains('/') && !it.startsWith("Etc/") && !it.startsWith("SystemV/") }.sorted() }
    val list = remember(f) { val k = f.trim().replace(' ', '_'); if (k.isEmpty()) (listOf(TimeZone.getDefault().id, "America/New_York", "America/Chicago", "America/Denver", "America/Los_Angeles", "America/Havana", "America/Mexico_City", "America/Bogota", "America/Caracas", "America/Santo_Domingo", "America/Argentina/Buenos_Aires", "Europe/Madrid") + all).distinct() else all.filter { it.contains(k, true) || TimeZone.getTimeZone(it).displayName.contains(f.trim(), true) } }
    AlertDialog(close, title = { Text("Zona horaria") }, confirmButton = { TextButton(close) { Text("Cerrar") } }, text = {
        Column { Field(f, { f = it }, "Ciudad o país (en inglés)"); Spacer(Modifier.height(8.dp))
            LazyColumn(Modifier.heightIn(max = 380.dp)) { items(list) { z -> Row(Modifier.fillMaxWidth().clickable { on(z) }.padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(city(z), fontWeight = if (z == sel) FontWeight.Bold else null); Text(if (z == TimeZone.getDefault().id) "$z, la de este teléfono" else z, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }; Text(gmt(z), style = MaterialTheme.typography.bodySmall) } } } }
    })
}
