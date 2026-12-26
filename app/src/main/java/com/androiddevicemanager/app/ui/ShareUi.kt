package com.androiddevicemanager.app.ui

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.androiddevicemanager.app.*
import com.androiddevicemanager.app.net.Share
import com.androiddevicemanager.app.net.size
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.launch
import java.io.File

object Outbox { var files by mutableStateOf<List<File>>(emptyList()) }

private fun qr(t: String): android.graphics.Bitmap { val m = QRCodeWriter().encode(t, BarcodeFormat.QR_CODE, 420, 420); val px = IntArray(420 * 420) { if (m[it % 420, it / 420]) 0xFF000000.toInt() else -1 }; return android.graphics.Bitmap.createBitmap(px, 420, 420, android.graphics.Bitmap.Config.ARGB_8888) }

@Composable fun ShareScreen() = Page("Compartir por la red", "Con LocalSend o con un navegador, sin Internet") {
    val busy = remember { mutableStateOf(false) }; val seeking = remember { mutableStateOf(false) }; var code by remember { mutableStateOf("") }
    val pick = rememberPicker(busy) { Outbox.files = Outbox.files + it }
    val pickWeb = rememberPicker(busy) { Share.webFiles.addAll(it) }
    LaunchedEffect(Unit) { if (Store.p.getBoolean("share", true)) Share.start() }
    LaunchedEffect(Share.on) { if (Share.on) Ui.act(busy = seeking) { Share.search() } }
    val fs = Outbox.files
    Column(Modifier.verticalScroll(rememberScrollState()).padding(pagePad), gap) {
        Box1(pad = 0.dp) { Toggle("Visible para otros equipos", if (Share.on) "Se ve como «${Share.alias}» en LocalSend" else "Actívalo para enviar y recibir", Share.on) { v -> Store.p.edit().putBoolean("share", v).apply(); if (v) Share.start() else Share.stop() } }
        Share.error?.let { Note(it, false, Icons.Rounded.ErrorOutline) }
        Heading("Enviar")
        Box1 { Column(verticalArrangement = gap) {
            if (fs.isEmpty()) Text("Elige qué enviar y después toca el equipo que lo recibe.") else Text("${if (fs.size == 1) fs[0].name else "${fs.size} archivos"}, ${size(fs.sumOf { it.length() })}", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Soft(if (fs.isEmpty()) "Elegir archivos" else "Añadir más", Icons.Rounded.AttachFile, enabled = !busy.value, onClick = pick); if (fs.isNotEmpty()) Soft("Quitar") { Outbox.files = emptyList() } }
        } }
        Group {
            Share.peers.forEach { p -> Line(if (p.type == "mobile") Icons.Rounded.Smartphone else Icons.Rounded.Computer, p.alias, listOf(p.model, p.host).filter { it.isNotBlank() }.joinToString(" · ")) {
                if (fs.isNotEmpty()) { Share.send(p, fs, code = code); Outbox.files = emptyList(); Ui.say("Enviando a ${p.alias}") } else Ui.prompt = Prompt("Enviar texto a ${p.alias}", "Texto o enlace", "", "Enviar") { Share.send(p, emptyList(), it, code) }
            } }
            if (Share.on && Share.peers.isEmpty()) Text(if (seeking.value) "Buscando equipos con LocalSend…" else "No aparece ninguno. Abre LocalSend en el otro equipo, en la misma red Wi-Fi.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (Share.on) Row(Modifier.padding(12.dp), Arrangement.spacedBy(8.dp)) { Soft("Buscar", Icons.Rounded.Refresh, enabled = !seeking.value) { Ui.act(busy = seeking) { Share.search() } }; Soft("Por IP") { Ui.prompt = Prompt("Añadir por IP", "Dirección IP", "", "Buscar") { h -> Ui.act { Ui.say(if (Share.probe(h) != null) "Encontrado" else "No hay LocalSend en $h") } } }; Soft(if (code.isBlank()) "PIN" else "PIN: $code") { Ui.prompt = Prompt("PIN del otro equipo", "Solo si lo pide", code, "Guardar") { code = it } } }
        }
        Heading("Sin LocalSend: desde un navegador")
        Box1 {
            if (Share.webPort == 0) Column(verticalArrangement = gap) { Text("Abre una página en el televisor o la computadora para descargar archivos de este teléfono o enviarle otros."); Big("Abrir la página", Icons.Rounded.Language) { if (com.androiddevicemanager.app.adb.Hub.localIp() == null) Ui.say("Conecta este teléfono a una red Wi-Fi") else { Share.webFiles.clear(); Share.webFiles.addAll(fs); Ui.act { Share.startWeb() } } } }
            else Column(Modifier.fillMaxWidth(), gap, Alignment.CenterHorizontally) {
                val a = Share.webAddress(); Image(remember(a) { qr(a).asImageBitmap() }, "Código QR de la página", Modifier.size(190.dp))
                Text(a, fontSize = 20.sp, fontWeight = FontWeight.Bold); Text("PIN  ${Share.pin}", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text(if (Share.webFiles.isEmpty()) "Aún no ofreces archivos para descargar" else "Ofreces ${Share.webFiles.size} archivos", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Soft("Ofrecer archivos", Icons.Rounded.AttachFile, enabled = !busy.value, onClick = pickWeb); Soft("Cerrar") { Share.stopWeb() } }
                Note("No va cifrada: úsala solo en una red de confianza.", icon = Icons.Rounded.Shield)
            }
        }
        if (Share.texts.isNotEmpty()) Group("Textos recibidos") { Share.texts.forEach { (w, t) -> Line(Icons.AutoMirrored.Rounded.Message, t.take(200), "De $w. Toca para copiar") { copyText(t) } } }
        Note("Lo recibido queda en Descargas, Android Device Manager, Recibidos.")
    }
}

@Composable fun SettingsScreen() = Page("Ajustes") {
    val c = LocalContext.current; val (files, ask) = rememberFileAccess(); var lic by remember { mutableStateOf(false) }; var name by remember { mutableStateOf(Share.alias) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(pagePad), gap) {
        Heading("Apariencia")
        Box1 { Pick(listOf("sistema" to "Como el teléfono", "claro" to "Claro", "oscuro" to "Oscuro"), Ui.theme) { Ui.theme = it; Store.p.edit().putString("theme", it).apply() } }
        Group("Este teléfono") {
            Line(Icons.Rounded.Badge, "Nombre en la red", name) { Ui.prompt = Prompt("Nombre en la red", "Nombre", name, "Guardar") { Share.alias = it; name = Share.alias } }
            Line(Icons.Rounded.FolderOpen, "Acceso a los archivos", if (files) "Permitido" else "Falta el permiso para copiar archivos", end = if (files) ({ Icon(Icons.Rounded.CheckCircle, "Permitido", tint = good) }) else null, onClick = if (files) null else ask)
            Line(Icons.Rounded.Download, "Dónde se guarda todo", "Descargas, Android Device Manager", end = {})
        }
        Group("Ayuda") {
            Line(Icons.AutoMirrored.Rounded.HelpOutline, "Activar la depuración ADB") { Nav.go(Screen.Help) }
            Line(Icons.Rounded.Code, if (lic) "Ocultar licencias" else "Licencias de código abierto") { lic = !lic }
            if (lic) Text(remember { App.it.assets.open("licencias.txt").use { it.readBytes().decodeToString() } }, Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
        }
        Note("Versión ${BuildConfig.VERSION_NAME}. Sin cuentas, sin anuncios y sin límites. Tus datos no salen de este teléfono ni de tu red.")
    }
}
