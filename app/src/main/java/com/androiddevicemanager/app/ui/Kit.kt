package com.androiddevicemanager.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.androiddevicemanager.app.App
import com.androiddevicemanager.app.Store
import com.androiddevicemanager.app.adb.explain
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// ——— Navegación, avisos y confirmaciones

object Nav {
    val stack = mutableStateListOf<Screen>(Screen.Home)
    fun go(s: Screen) { stack.add(s) }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    fun home() { while (stack.size > 1) stack.removeAt(stack.lastIndex) }
}

class Question(val title: String, val text: String, val yes: String, val danger: Boolean, val run: () -> Unit)
class Prompt(val title: String, val label: String, val start: String, val yes: String, val run: (String) -> Unit)

object Ui {
    var question by mutableStateOf<Question?>(null)
    var prompt by mutableStateOf<Prompt?>(null)
    var theme by mutableStateOf("sistema")
    val bar = SnackbarHostState()
    fun say(t: String) { App.scope.launch { bar.currentSnackbarData?.dismiss(); bar.showSnackbar(t, duration = if (t.length > 60) SnackbarDuration.Long else SnackbarDuration.Short) } }
    fun ask(title: String, text: String, yes: String, danger: Boolean = false, run: () -> Unit) { question = Question(title, text, yes, danger, run) }
    /** Ejecuta algo contra un equipo y cuenta el fallo, si lo hay, en palabras entendibles. */
    fun act(done: String? = null, busy: MutableState<Boolean>? = null, block: suspend () -> Unit): Job = App.scope.launch {
        busy?.value = true
        try { block(); if (done != null) say(done) } catch (e: CancellationException) { throw e } catch (e: Throwable) { say(explain(e)) } finally { busy?.value = false }
    }
}

// ——— Tema

private val Blue = Color(0xFF1D4ED8)
private val light = lightColorScheme(
    primary = Blue, onPrimary = Color.White, primaryContainer = Color(0xFFDFE8FD), onPrimaryContainer = Color(0xFF12337F),
    secondary = Color(0xFF475467), secondaryContainer = Color(0xFFDFE8FD), onSecondaryContainer = Color(0xFF12337F),
    background = Color(0xFFF3F5F8), onBackground = Color(0xFF14181F), surface = Color(0xFFF3F5F8), onSurface = Color(0xFF14181F),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White, surfaceContainer = Color.White, surfaceContainerHigh = Color.White, surfaceContainerHighest = Color(0xFFE7EBF1),
    onSurfaceVariant = Color(0xFF55606F), outline = Color(0xFF8A94A3), outlineVariant = Color(0xFFDCE1E8), error = Color(0xFFB42318), errorContainer = Color(0xFFFCE4E1), onErrorContainer = Color(0xFF7A1710),
)
private val dark = darkColorScheme(
    primary = Color(0xFF8FB2FF), onPrimary = Color(0xFF0A1F52), primaryContainer = Color(0xFF1F3260), onPrimaryContainer = Color(0xFFD6E2FF),
    secondary = Color(0xFFB4BFCD), secondaryContainer = Color(0xFF1F3260), onSecondaryContainer = Color(0xFFD6E2FF),
    background = Color(0xFF0F1217), onBackground = Color(0xFFE8EBF0), surface = Color(0xFF0F1217), onSurface = Color(0xFFE8EBF0),
    surfaceContainerLowest = Color(0xFF1A1F27), surfaceContainerLow = Color(0xFF1A1F27), surfaceContainer = Color(0xFF1A1F27), surfaceContainerHigh = Color(0xFF232933), surfaceContainerHighest = Color(0xFF2B323D),
    onSurfaceVariant = Color(0xFFA7B0BD), outline = Color(0xFF778292), outlineVariant = Color(0xFF2E3541), error = Color(0xFFFF9C91), errorContainer = Color(0xFF55201B), onErrorContainer = Color(0xFFFFDAD5),
)
val isDark: Boolean @Composable get() = when (Ui.theme) { "claro" -> false; "oscuro" -> true; else -> isSystemInDarkTheme() }
val good: Color @Composable get() = if (isDark) Color(0xFF6BDB9A) else Color(0xFF13703A)
val warn: Color @Composable get() = if (isDark) Color(0xFFF5C168) else Color(0xFF8F5200)

@Composable fun Theme(content: @Composable () -> Unit) {
    LaunchedEffect(Unit) { Ui.theme = Store.p.getString("theme", "sistema")!! }
    val b = Typography()
    MaterialTheme(if (isDark) dark else light, typography = b.copy(
        headlineSmall = TextStyle(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold), titleLarge = TextStyle(fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold),
        titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold), bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp), bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
    ), content = content)
}

// ——— Piezas

@Composable fun Page(title: String, sub: String? = null, back: Boolean = true, actions: @Composable RowScope.() -> Unit = {}, bottom: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = if (back) 4.dp else 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (back) IconButton(Nav::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Atrás") }
            Column(Modifier.weight(1f).padding(start = if (back) 4.dp else 0.dp)) {
                Text(title, Modifier.semantics { heading() }, style = if (back) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            actions()
        }
        Column(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { Column(Modifier.widthIn(max = 900.dp).fillMaxSize(), content = content) }
        bottom()
    }
}

val gap = Arrangement.spacedBy(10.dp)
val pagePad = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp)

@Composable fun Box1(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, color: Color = MaterialTheme.colorScheme.surfaceContainerLowest, pad: Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(modifier.fillMaxWidth().clip(shape).background(color).then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).padding(pad), content = content)
}

@Composable fun Badge1(icon: ImageVector, tint: Color = MaterialTheme.colorScheme.primary, size: Dp = 42.dp) =
    Box(Modifier.size(size).clip(RoundedCornerShape(13.dp)).background(tint.copy(alpha = .12f)), Alignment.Center) { Icon(icon, null, Modifier.size(size * .55f), tint) }

/** Fila con icono, título, explicación y algo opcional al final. */
@Composable fun Line(icon: ImageVector, title: String, text: String? = null, danger: Boolean = false, end: @Composable (() -> Unit)? = null, onClick: (() -> Unit)? = null) {
    val tint = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Badge1(icon, tint, 38.dp)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (danger) tint else MaterialTheme.colorScheme.onSurface)
            if (text != null) Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (end != null) end() else if (onClick != null) Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.outline)
    }
}

@Composable fun Group(title: String? = null, content: @Composable ColumnScope.() -> Unit) = Column {
    if (title != null) Heading(title)
    Box1(pad = 0.dp, content = content)
}

@Composable fun Heading(t: String) = Text(t, Modifier.padding(start = 6.dp, top = 12.dp, bottom = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable fun Big(text: String, icon: ImageVector? = null, modifier: Modifier = Modifier, enabled: Boolean = true, busy: Boolean = false, onClick: () -> Unit) =
    Button(onClick, modifier.fillMaxWidth().heightIn(min = 54.dp), enabled && !busy, RoundedCornerShape(16.dp)) {
        if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else if (icon != null) Icon(icon, null, Modifier.size(20.dp))
        if (busy || icon != null) Spacer(Modifier.width(10.dp)); Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }

@Composable fun Soft(text: String, icon: ImageVector? = null, modifier: Modifier = Modifier, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    val c = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    OutlinedButton(onClick, modifier.heightIn(min = 48.dp), enabled, RoundedCornerShape(14.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), colors = ButtonDefaults.outlinedButtonColors(contentColor = c), contentPadding = PaddingValues(horizontal = 14.dp)) {
        if (icon != null) { Icon(icon, null, Modifier.size(19.dp)); Spacer(Modifier.width(8.dp)) }; Text(text)
    }
}

@Composable fun Field(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, type: KeyboardType = KeyboardType.Text, action: ImeAction = ImeAction.Done, single: Boolean = true, onDone: () -> Unit = {}) =
    OutlinedTextField(value, onChange, modifier.fillMaxWidth(), label = { Text(label) }, singleLine = single, shape = RoundedCornerShape(14.dp), keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = if (single) action else ImeAction.Default, autoCorrectEnabled = false), keyboardActions = KeyboardActions { onDone(); defaultKeyboardAction(action) },
        colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest, focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest, unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant))

@Composable fun Find(value: String, onChange: (String) -> Unit, hint: String) = OutlinedTextField(value, onChange, Modifier.fillMaxWidth().padding(horizontal = 16.dp), placeholder = { Text(hint) }, singleLine = true, shape = CircleShape,
    leadingIcon = { Icon(Icons.Rounded.Search, null) }, trailingIcon = { if (value.isNotEmpty()) IconButton({ onChange("") }) { Icon(Icons.Rounded.Close, "Borrar búsqueda") } },
    colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest, focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest, unfocusedBorderColor = Color.Transparent))

@Composable fun Pick(options: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit) = FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    options.forEach { (k, t) -> FilterChip(k == selected, { onPick(k) }, { Text(t) }) }
}

@Composable fun Empty(icon: ImageVector, title: String, text: String, action: @Composable () -> Unit = {}) = Column(Modifier.fillMaxWidth().padding(28.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
    Badge1(icon, size = 64.dp); Text(title, style = MaterialTheme.typography.titleLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center); action()
}

@Composable fun Loading(t: String) = Column(Modifier.fillMaxWidth().padding(40.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) { CircularProgressIndicator(); Text(t, color = MaterialTheme.colorScheme.onSurfaceVariant) }

@Composable fun Note(text: String, tone: Boolean? = null, icon: ImageVector? = null) {
    val c = when (tone) { true -> good; false -> MaterialTheme.colorScheme.error; null -> MaterialTheme.colorScheme.onSurfaceVariant }
    Row(verticalAlignment = Alignment.CenterVertically) { if (icon != null) { Icon(icon, null, Modifier.size(18.dp), c); Spacer(Modifier.width(8.dp)) }; Text(text, color = c, style = MaterialTheme.typography.bodyMedium) }
}

@Composable fun Dialogs() {
    Ui.question?.let { d ->
        AlertDialog({ Ui.question = null }, title = { Text(d.title) }, text = { Text(d.text) }, dismissButton = { TextButton({ Ui.question = null }) { Text("Cancelar") } },
            confirmButton = { Button({ Ui.question = null; d.run() }, colors = if (d.danger) ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError) else ButtonDefaults.buttonColors()) { Text(d.yes) } })
    }
    Ui.prompt?.let { d ->
        var v by remember(d) { mutableStateOf(d.start) }
        fun ok() { if (v.isNotBlank()) { Ui.prompt = null; d.run(v.trim()) } }
        AlertDialog({ Ui.prompt = null }, title = { Text(d.title) }, text = { Field(v, { v = it }, d.label, onDone = ::ok) }, dismissButton = { TextButton({ Ui.prompt = null }) { Text("Cancelar") } }, confirmButton = { Button(::ok, enabled = v.isNotBlank()) { Text(d.yes) } })
    }
}
