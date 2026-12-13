package com.hudhur.core.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hudhur.core.data.userMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate

/** The old apps' palette. */
object C {
    val Bg = Color(0xFF0F1320)
    val Surface = Color(0xFF161B2E)
    val Card = Color(0xFF1C2238)
    val Border = Color(0xFF2A3050)
    val Text = Color(0xFFE8ECF5)
    val Text2 = Color(0xFF8892A4)
    val Gold = Color(0xFFF5A623)
    val Green = Color(0xFF22C55E)
    val Red = Color(0xFFEF4444)
    val Blue = Color(0xFF3B82F6)
    val Purple = Color(0xFF8B5CF6)
    val Orange = Color(0xFFFB923C)
    fun named(n: String) = when (n) { "green" -> Green; "red" -> Red; "blue" -> Blue; "purple" -> Purple; "orange" -> Orange; "gold" -> Gold; else -> Text2 }
}

@Composable
fun BasmaTheme(accent: Color = C.Gold, content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = accent, onPrimary = Color(0xFF111111), secondary = C.Blue, tertiary = C.Purple, error = C.Red,
        background = C.Bg, surface = C.Surface, surfaceVariant = C.Card, surfaceContainer = C.Surface,
        surfaceContainerHigh = C.Card, surfaceContainerHighest = C.Card, onBackground = C.Text, onSurface = C.Text,
        onSurfaceVariant = C.Text2, outline = C.Border,
    )
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(colorScheme = scheme) {
            Box(Modifier.fillMaxSize().background(C.Bg)) {
                content()
                LoadingOverlay()
                ToastHost()
            }
        }
    }
}

// ── toasts & loading overlay (showToast / showLoading) ──────────────────
data class ToastMsg(val text: String, val type: String, val id: Long = System.nanoTime())

object Ui {
    val toasts = MutableStateFlow<List<ToastMsg>>(emptyList())
    val loading = MutableStateFlow<String?>(null)
    fun toast(text: String, type: String = "info") { toasts.value = toasts.value + ToastMsg(text, type) }
    fun ok(text: String) = toast(text, "success")
    fun err(text: String) = toast(text, "error")
    fun showLoading(text: String = "جاري التحميل...") { loading.value = text }
    fun hideLoading() { loading.value = null }
}

/** Runs a suspend block with the loading overlay, turning failures into a red toast. */
fun CoroutineScope.task(loading: String? = null, onError: ((Throwable) -> Unit)? = null, block: suspend () -> Unit) = launch {
    if (loading != null) Ui.showLoading(loading)
    try { block() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) {
        if (onError != null) onError(e) else Ui.err(e.userMessage())
    } finally { if (loading != null) Ui.hideLoading() }
}

@Composable
private fun ToastHost() {
    val list by Ui.toasts.collectAsState()
    Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        list.takeLast(3).forEach { t ->
            LaunchedEffect(t.id) { delay(3000); Ui.toasts.value = Ui.toasts.value.filterNot { it.id == t.id } }
            val c = when (t.type) { "success" -> C.Green; "error" -> C.Red; else -> C.Blue }
            Surface(shape = RoundedCornerShape(12.dp), color = C.Card, border = BorderStroke(1.dp, c), modifier = Modifier.padding(4.dp).widthIn(max = 420.dp).padding(horizontal = 16.dp)) {
                Text(t.text, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), color = C.Text, fontSize = 14.sp, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun LoadingOverlay() {
    val text by Ui.loading.collectAsState()
    if (text != null) Box(Modifier.fillMaxSize().background(Color(0xCC0F1320)).clickable(enabled = true) {}, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = C.Gold)
            Spacer(Modifier.height(14.dp))
            Text(text!!, color = C.Text, fontSize = 15.sp)
        }
    }
}

// ── building blocks ─────────────────────────────────────────────────────
@Composable
fun Page(modifier: Modifier = Modifier, padding: PaddingValues = PaddingValues(0.dp), content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).imePadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), content = content,
    )
}

@Composable
fun BCard(modifier: Modifier = Modifier, border: Color = C.Border, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.Card).border(1.dp, border, RoundedCornerShape(16.dp))
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp), content = content,
    )
}

@Composable
fun SectionTitle(text: String, color: Color = C.Gold) = Text(text, color = color, fontWeight = FontWeight.Bold, fontSize = 16.sp)

@Composable
fun Hint(text: String, color: Color = C.Text2, size: Int = 12) = Text(text, color = color, fontSize = size.sp)

@Composable
fun Badge(text: String, color: Color) {
    Text(text, Modifier.clip(RoundedCornerShape(20.dp)).background(color.copy(alpha = .15f)).padding(horizontal = 10.dp, vertical = 4.dp),
        color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
}

@Composable
fun Btn(text: String, modifier: Modifier = Modifier.fillMaxWidth(), color: Color = C.Gold, enabled: Boolean = true, small: Boolean = false, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = enabled, modifier = modifier.height(if (small) 40.dp else 50.dp),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = if (color == C.Gold) Color(0xFF111111) else Color.White,
            disabledContainerColor = C.Border, disabledContentColor = C.Text2),
        contentPadding = PaddingValues(horizontal = 12.dp),
    ) { Text(text, fontWeight = FontWeight.Bold, fontSize = if (small) 13.sp else 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

@Composable
fun GhostBtn(text: String, modifier: Modifier = Modifier, color: Color = C.Text2, onClick: () -> Unit) =
    TextButton(onClick = onClick, modifier = modifier) { Text(text, color = color, fontSize = 14.sp) }

@Composable
fun Field(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier.fillMaxWidth(), number: Boolean = false, lines: Int = 1, password: Boolean = false, placeholder: String? = null) {
    OutlinedTextField(
        value, onChange, modifier, label = { Text(label) }, singleLine = lines == 1, minLines = lines,
        placeholder = placeholder?.let { { Text(it, color = C.Text2) } },
        keyboardOptions = KeyboardOptions(keyboardType = when { password -> KeyboardType.Password; number -> KeyboardType.Number; else -> KeyboardType.Text }),
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        shape = RoundedCornerShape(12.dp),
    )
}

@Composable
fun Row2(content: @Composable RowScope.() -> Unit) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), content = content)

@Composable
fun InfoRow(k: String, v: String, color: Color = C.Text) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(k, color = C.Text2, fontSize = 14.sp)
        Spacer(Modifier.width(10.dp))
        Text(v, color = color, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End)
    }
}

@Composable
fun Stat(value: String, label: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(C.Surface).border(1.dp, C.Border, RoundedCornerShape(12.dp)).padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = color, fontSize = 22.sp, fontWeight = FontWeight.Black)
        Text(label, color = C.Text2, fontSize = 11.sp, textAlign = TextAlign.Center)
    }
}

@Composable
fun Empty(icon: String, text: String) {
    Column(Modifier.fillMaxWidth().padding(36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(icon, fontSize = 44.sp); Spacer(Modifier.height(8.dp)); Text(text, color = C.Text2, textAlign = TextAlign.Center)
    }
}

@Composable
fun Spinner() = Box(Modifier.fillMaxWidth().padding(30.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = C.Gold) }

@Composable
fun Confirm(title: String, msg: String, ok: String = "تأكيد", onOk: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, containerColor = C.Card,
        title = { Text(title, fontWeight = FontWeight.Bold) }, text = { Text(msg) },
        confirmButton = { TextButton(onClick = { onDismiss(); onOk() }) { Text(ok, color = C.Red, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } })
}

/** A simple dropdown <select>. */
@Composable
fun Select(label: String, options: List<Pair<String, String>>, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier.fillMaxWidth()) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { open = true }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, C.Border)) {
            Column(Modifier.weight(1f)) {
                Text(label, color = C.Text2, fontSize = 11.sp)
                Text(options.firstOrNull { it.first == value }?.second ?: "اختر...", color = C.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text("▾", color = C.Text2)
        }
        DropdownMenu(open, { open = false }) {
            options.forEach { (k, v) -> DropdownMenuItem(text = { Text(v) }, onClick = { open = false; onChange(k) }) }
        }
    }
}

@Composable
fun Chips(options: List<Pair<String, String>>, value: String, onChange: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScrollCompat(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (k, v) ->
            val sel = k == value
            Text(v, Modifier.clip(RoundedCornerShape(20.dp)).background(if (sel) C.Gold else C.Surface).border(1.dp, if (sel) C.Gold else C.Border, RoundedCornerShape(20.dp))
                .clickable { onChange(k) }.padding(horizontal = 14.dp, vertical = 8.dp), color = if (sel) Color(0xFF111111) else C.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun Modifier.horizontalScrollCompat(): Modifier = this.then(Modifier.horizontalScroll(rememberScrollState()))

/** Date picker field (value "YYYY-MM-DD"). */
@Composable
fun DateField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier.fillMaxWidth(), min: String? = null, max: String? = null) {
    val ctx = LocalContext.current
    PickerBox(label, value.ifBlank { "--" }, modifier) {
        val d = runCatching { LocalDate.parse(value) }.getOrElse { LocalDate.now() }
        DatePickerDialog(ctx, { _, y, m, day -> onChange(LocalDate.of(y, m + 1, day).toString()) }, d.year, d.monthValue - 1, d.dayOfMonth).apply {
            min?.let { runCatching { datePicker.minDate = LocalDate.parse(it).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() } }
            max?.let { runCatching { datePicker.maxDate = LocalDate.parse(it).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() } }
        }.show()
    }
}

/** Time picker field (value "HH:mm"). */
@Composable
fun TimeField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    PickerBox(label, value.ifBlank { "--:--" }, modifier) {
        val p = value.split(":"); val h = p.getOrNull(0)?.toIntOrNull() ?: 8; val m = p.getOrNull(1)?.toIntOrNull() ?: 0
        TimePickerDialog(ctx, { _, hh, mm -> onChange("%02d:%02d".format(hh, mm)) }, h, m, false).show()
    }
}

@Composable
private fun PickerBox(label: String, shown: String, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).border(1.dp, C.Border, RoundedCornerShape(12.dp)).clickable { onClick() }.padding(horizontal = 14.dp, vertical = 8.dp)) {
        Text(label, color = C.Text2, fontSize = 11.sp)
        Text(shown, color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun CopyRow(label: String, value: String) {
    val cb = LocalClipboardManager.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.Surface).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(label, color = C.Text2, fontSize = 12.sp); Text(value, color = C.Gold, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
        TextButton(onClick = { cb.setText(AnnotatedString(value)); Ui.ok("تم النسخ") }) { Text("📋 نسخ") }
    }
}

/** 4–6 digit PIN pad with dots (the old pin screens). */
@Composable
fun PinPad(value: String, error: String?, onKey: (String) -> Unit, onDel: () -> Unit, extra: (@Composable () -> Unit)? = null) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(maxOf(4, value.length)) { i ->
                Box(Modifier.size(16.dp).clip(CircleShape).background(if (i < value.length) C.Gold else C.Border))
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(error ?: "", color = C.Red, fontSize = 13.sp, modifier = Modifier.height(20.dp))
        Spacer(Modifier.height(8.dp))
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "", "0", "⌫")
        keys.chunked(3).forEach { row ->
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                    row.forEach { k ->
                        Box(Modifier.size(70.dp).clip(CircleShape).background(if (k.isEmpty()) Color.Transparent else C.Card)
                            .then(if (k.isEmpty()) Modifier else Modifier.border(1.dp, C.Border, CircleShape).clickable { if (k == "⌫") onDel() else if (value.length < 6) onKey(k) }),
                            contentAlignment = Alignment.Center) { Text(k, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = C.Text) }
                    }
                }
            }
        }
        extra?.invoke()
    }
}

@Composable
fun Logo(emoji: String, size: Int = 64) {
    Box(Modifier.size((size * 1.4).dp).clip(RoundedCornerShape(24.dp)).background(Brush.linearGradient(listOf(C.Gold.copy(.25f), C.Purple.copy(.2f)))), contentAlignment = Alignment.Center) {
        Text(emoji.ifBlank { "🏭" }, fontSize = size.sp)
    }
}

/** Full-screen centered column used by splash/login/blocked screens. */
@Composable
fun CenterScreen(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).imePadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center, content = content)
}

@Composable
fun BlockedScreen(icon: String, title: String, msg: String, onLogout: () -> Unit) = CenterScreen {
    Text(icon, fontSize = 64.sp); Spacer(Modifier.height(12.dp))
    Text(title, fontSize = 22.sp, fontWeight = FontWeight.Black, color = C.Red, textAlign = TextAlign.Center)
    Spacer(Modifier.height(10.dp)); Text(msg, color = C.Text2, textAlign = TextAlign.Center)
    Spacer(Modifier.height(24.dp)); GhostBtn("🚪 تسجيل الخروج من هذا الجهاز", onClick = onLogout)
}

/** Old-style top bar with a title and actions. */
@Composable
fun TopBar(title: String, sub: String? = null, start: (@Composable () -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().background(C.Surface).statusBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        start?.invoke()
        Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
            Text(title, fontWeight = FontWeight.Black, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            sub?.let { Text(it, color = C.Text2, fontSize = 12.sp, maxLines = 1) }
        }
        actions()
    }
}

@Composable
fun IconTxt(icon: String, badge: Int = 0, onClick: () -> Unit) {
    Box(Modifier.size(42.dp).clip(CircleShape).clickable { onClick() }, contentAlignment = Alignment.Center) {
        Text(icon, fontSize = 20.sp)
        if (badge > 0) Text(badge.toString(), Modifier.align(Alignment.TopEnd).clip(CircleShape).background(C.Red).padding(horizontal = 5.dp), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun ScrollRow(content: @Composable RowScope.() -> Unit) = Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)

@Composable
fun rememberScope(): CoroutineScope = rememberCoroutineScope()

@Composable
fun Visible(v: Boolean, content: @Composable () -> Unit) = AnimatedVisibility(v) { content() }
