package com.androiddevicemanager.app.ui

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.androiddevicemanager.app.adb.*

/** Teclas por el canal rápido; si el equipo no lo admite, con `input`, más lento pero universal. */
private class Keys(val l: Link) {
    var fast by mutableStateOf<Mirror?>(null); var ready by mutableStateOf(false)
    fun press(code: Int, long: Boolean = false) {
        val m = fast
        if (m != null && m.ended == null) m.key(code, long) else Ui.act { l.sh("input keyevent ${if (long) "--longpress " else ""}$code") }
    }
    fun text(t: String) {
        val m = fast
        if (m != null && m.ended == null) return m.text(t)
        if (t.any { it.code !in 32..126 }) return Ui.say("Este equipo solo acepta letras sin tildes desde aquí")
        Ui.act { l.sh("input text ${q(t.replace("%", "\\%").replace(" ", "%s"))}") }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun Key(icon: ImageVector?, name: String, modifier: Modifier = Modifier.size(64.dp), shape: Shape = CircleShape, color: Color = MaterialTheme.colorScheme.surfaceContainerLowest, label: String? = null, tint: Color = MaterialTheme.colorScheme.onSurface, hold: (() -> Unit)? = null, on: () -> Unit) {
    val buzz = LocalHapticFeedback.current
    Column(modifier.clip(shape).background(color).combinedClickable(onClickLabel = name, onLongClick = hold?.let { h -> { buzz.performHapticFeedback(HapticFeedbackType.LongPress); h() } }) { buzz.performHapticFeedback(HapticFeedbackType.TextHandleMove); on() }, Arrangement.Center, Alignment.CenterHorizontally) {
        if (icon != null) Icon(icon, name, Modifier.size(28.dp), tint) else Text(label ?: name, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = tint)
    }
}

@Composable private fun Pad(size: Dp, press: (Int, Boolean) -> Unit) = Box(Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
    val s = Modifier.size(size * .34f)
    @Composable fun arrow(i: ImageVector, t: String, c: Int, a: Alignment) = Key(i, t, s.align(a), color = Color.Transparent, hold = { repeat(5) { press(c, false) } }) { press(c, false) }
    arrow(Icons.Rounded.KeyboardArrowUp, "Arriba", 19, Alignment.TopCenter); arrow(Icons.Rounded.KeyboardArrowDown, "Abajo", 20, Alignment.BottomCenter)
    arrow(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Izquierda", 21, Alignment.CenterStart); arrow(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Derecha", 22, Alignment.CenterEnd)
    Key(null, "Aceptar", s.align(Alignment.Center), color = MaterialTheme.colorScheme.primary, label = "OK", tint = MaterialTheme.colorScheme.onPrimary, hold = { press(23, true) }) { press(23, false) }
}

@Composable fun RemoteScreen(d: Device, l: Link) = Page("Control remoto", d.name) {
    val k = remember { Keys(l) }; var t by rememberSaveable { mutableStateOf("") }; var numbers by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { runCatching { Mirror.start(l, false) }.onSuccess { k.fast = it }; k.ready = true }
    DisposableEffect(Unit) { onDispose { k.fast?.close() } }
    val press = { c: Int, long: Boolean -> k.press(c, long) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > 640.dp
        @Composable fun basics() = Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                Key(Icons.Rounded.PowerSettingsNew, "Encender o suspender", tint = MaterialTheme.colorScheme.error) { press(26, false) }
                Key(Icons.Rounded.Menu, "Menú") { press(82, false) }
                Key(Icons.Rounded.Settings, "Ajustes") { Ui.act { l.sh("am start -a android.settings.SETTINGS") } }
            }
            Pad(256.dp, press)
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) { Key(Icons.AutoMirrored.Rounded.ArrowBack, "Atrás") { press(4, false) }; Key(Icons.Rounded.Home, "Inicio", hold = { press(3, true) }) { press(3, false) }; Key(Icons.Rounded.CropSquare, "Apps recientes") { press(187, false) } }
        }
        @Composable fun more() = Column(Modifier.widthIn(max = 420.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { Key(Icons.AutoMirrored.Rounded.VolumeDown, "Bajar volumen", hold = { repeat(5) { press(25, false) } }) { press(25, false) }; Key(Icons.AutoMirrored.Rounded.VolumeOff, "Silenciar") { press(164, false) }; Key(Icons.AutoMirrored.Rounded.VolumeUp, "Subir volumen", hold = { repeat(5) { press(24, false) } }) { press(24, false) } }
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { Key(Icons.Rounded.FastRewind, "Retroceder") { press(89, false) }; Key(Icons.Rounded.PlayArrow, "Reproducir o pausar") { press(85, false) }; Key(Icons.Rounded.FastForward, "Avanzar") { press(90, false) } }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(t, { t = it }, "Escribir en el equipo", Modifier.weight(1f)) { if (t.isNotEmpty()) { k.text(t); t = "" } }
                FilledIconButton({ if (t.isNotEmpty()) { k.text(t); t = "" } }, Modifier.size(52.dp)) { Icon(Icons.AutoMirrored.Rounded.Send, "Enviar texto") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Soft("Borrar", Icons.AutoMirrored.Rounded.Backspace) { press(67, false) }; Soft("Intro", Icons.AutoMirrored.Rounded.KeyboardReturn) { press(66, false) }; Soft(if (numbers) "Ocultar" else "123") { numbers = !numbers } }
            if (numbers) listOf("123", "456", "789", "0").forEach { r -> Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { r.forEach { c -> Key(null, "$c", Modifier.size(76.dp, 54.dp), RoundedCornerShape(16.dp)) { press(7 + (c - '0'), false) } } } }
            if (!k.ready) Note("Preparando el mando rápido…") else if (k.fast == null) Note("Este equipo usa el modo compatible: cada tecla tarda un poco más.")
        }
        if (wide) Row(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) { basics(); more() }
        else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(24.dp), Alignment.CenterHorizontally) { basics(); more() }
    }
}

@SuppressLint("ClickableViewAccessibility")
@Composable fun MirrorScreen(d: Device, l: Link) {
    var m by remember { mutableStateOf<Mirror?>(null) }; var fail by remember { mutableStateOf<String?>(null) }; var turn by remember { mutableIntStateOf(0) }
    var quality by rememberSaveable { mutableStateOf("1280") }; var full by rememberSaveable { mutableStateOf(false) }
    val win = LocalActivity.current?.window
    DisposableEffect(Unit) { win?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); onDispose { win?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) } }
    LaunchedEffect(turn, quality) { fail = null; m?.close(); m = null; try { m = Mirror.start(l, true, quality.toInt(), if (quality == "720") 2_000_000 else if (quality == "1280") 4_000_000 else 8_000_000) } catch (e: java.util.concurrent.CancellationException) { throw e } catch (e: Throwable) { fail = explain(e) } }
    DisposableEffect(Unit) { onDispose { m?.close() } }
    val s = m
    val bad = fail ?: s?.ended
    @Composable fun view(mod: Modifier) = Box(mod.background(Color.Black), Alignment.Center) {
        when {
            bad != null -> Column(Modifier.padding(20.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) { Text(bad, color = Color.White); Button({ turn++ }) { Text("Reintentar") } }
            s == null -> Column(horizontalAlignment = Alignment.CenterHorizontally) { CircularProgressIndicator(); Text("Abriendo la pantalla", Modifier.padding(12.dp), color = Color.White) }
            else -> {
                key(s) { AndroidView({ c -> SurfaceView(c).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        var live = Any()
                        override fun surfaceCreated(h: SurfaceHolder) { val me = Any(); live = me; s.play(h.surface) { live === me } }
                        override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) = Unit
                        override fun surfaceDestroyed(h: SurfaceHolder) { live = Any() }
                    })
                    setOnTouchListener { v, e ->
                        fun at(i: Int, a: Int) = s.touch(a, e.getPointerId(i).toLong(), e.getX(i) / v.width, e.getY(i) / v.height)
                        when (e.actionMasked) {
                            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> at(e.actionIndex, 0)
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> at(e.actionIndex, 1)
                            MotionEvent.ACTION_CANCEL -> for (i in 0 until e.pointerCount) at(i, 1)
                            MotionEvent.ACTION_MOVE -> for (i in 0 until e.pointerCount) at(i, 2)
                        }
                        true
                    }
                } }, if (s.width > 0) Modifier.aspectRatio(s.width.toFloat() / s.height) else Modifier.fillMaxSize()) }
                if (s.frames == 0) CircularProgressIndicator()
            }
        }
    }
    @Composable fun keys() = Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(8.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        fun p(c: Int) { s?.key(c) }
        val z = Modifier.size(50.dp)
        Key(Icons.AutoMirrored.Rounded.ArrowBack, "Atrás", z) { p(4) }; Key(Icons.Rounded.Home, "Inicio", z) { p(3) }; Key(Icons.Rounded.CropSquare, "Recientes", z) { p(187) }
        if (d.tv) { Key(Icons.Rounded.KeyboardArrowUp, "Arriba", z) { p(19) }; Key(Icons.Rounded.KeyboardArrowDown, "Abajo", z) { p(20) }; Key(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Izquierda", z) { p(21) }; Key(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Derecha", z) { p(22) }; Key(null, "OK", z) { p(23) } }
        Key(Icons.AutoMirrored.Rounded.VolumeDown, "Bajar volumen", z) { p(25) }; Key(Icons.AutoMirrored.Rounded.VolumeUp, "Subir volumen", z) { p(24) }; Key(Icons.Rounded.PowerSettingsNew, "Encender o suspender", z) { p(26) }
        Key(Icons.Rounded.Keyboard, "Escribir", z) { Ui.prompt = Prompt("Escribir en ${d.name}", "Texto", "", "Enviar") { s?.text(it) } }
        Key(if (full) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen, if (full) "Salir de pantalla completa" else "Pantalla completa", z) { full = !full }
    }
    // El mismo árbol en los dos modos: así no se corta el vídeo al cambiar.
    Column(Modifier.fillMaxSize()) {
        if (!full) Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Nav::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Atrás") }
            Column(Modifier.weight(1f)) { Text("Ver pantalla", style = MaterialTheme.typography.titleLarge); Text(d.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (!full) Row(Modifier.padding(start = 16.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Pick2(listOf("720" to "Fluida", "1280" to "Normal", "1920" to "Nítida"), quality) { quality = it }
        }
        view(Modifier.weight(1f).fillMaxWidth()); keys()
    }
}
