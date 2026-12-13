package com.hudhur.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hudhur.core.data.DayStatus
import com.hudhur.core.model.Announcement
import com.hudhur.core.model.EmployeeRequest
import com.hudhur.core.model.RequestStatus
import com.hudhur.core.model.RequestType
import com.hudhur.core.ui.L
import com.hudhur.core.ui.theme.Brand
import com.hudhur.core.util.TimeUtils
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

data class Tab(val key: String, val label: String, val icon: ImageVector, val badge: Int = 0)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TabScaffold(
    title: String,
    subtitle: String?,
    tabs: List<Tab>,
    selected: String,
    onSelect: (String) -> Unit,
    snackbar: SnackbarHostState,
    actions: @Composable () -> Unit = {},
    fab: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(title, fontWeight = FontWeight.Bold)
                        subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                },
                actions = { actions() },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                tabs.forEach { t ->
                    NavigationBarItem(
                        selected = t.key == selected,
                        onClick = { onSelect(t.key) },
                        icon = {
                            BadgedBox(badge = { if (t.badge > 0) Badge { Text(t.badge.toString()) } }) {
                                Icon(t.icon, null)
                            }
                        },
                        label = { Text(t.label, maxLines = 1) },
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = fab,
        containerColor = MaterialTheme.colorScheme.background,
        content = content,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubScreen(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}, content: @Composable (PaddingValues) -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) } },
                actions = { actions() },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
        content = content,
    )
}

/** "‹  December 2026  ›" month switcher. */
@Composable
fun MonthSwitcher(ym: Long, onChange: (Long) -> Unit, maxYm: Long? = null) {
    val d = TimeUtils.monthStart(ym)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        IconButton(onClick = { onChange(TimeUtils.ym(d.minusMonths(1))) }) { Icon(Icons.Filled.ChevronLeft, null) }
        Text(TimeUtils.fmtMonth(d), fontWeight = FontWeight.Bold)
        IconButton(
            onClick = { onChange(TimeUtils.ym(d.plusMonths(1))) },
            enabled = maxYm == null || ym < maxYm,
        ) { Icon(Icons.Filled.ChevronRight, null) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(label: String, date: LocalDate, onChange: (LocalDate) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, modifier = modifier.fillMaxWidth()) {
        Icon(Icons.Filled.CalendarMonth, null)
        Spacer(Modifier.width(8.dp))
        Text("$label: ${TimeUtils.fmtDate(date)}")
    }
    if (open) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = date.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { onChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                    open = false
                }) { Text(L.t("تم", "OK")) }
            },
        ) { DatePicker(state) }
    }
}

fun requestTypeLabel(type: String) = when (type) {
    RequestType.LEAVE -> L.t("إجازة", "Leave")
    RequestType.PERMISSION -> L.t("استئذان", "Permission")
    RequestType.EXCUSE -> L.t("عذر تأخير/غياب", "Excuse")
    RequestType.DEVICE_CHANGE -> L.t("تغيير الجهاز", "Device change")
    else -> type
}

fun requestStatusLabel(s: String) = when (s) {
    RequestStatus.PENDING -> L.t("قيد المراجعة", "Pending")
    RequestStatus.APPROVED -> L.t("مقبول", "Approved")
    RequestStatus.REJECTED -> L.t("مرفوض", "Rejected")
    else -> s
}

fun requestStatusColor(s: String) = when (s) {
    RequestStatus.APPROVED -> Brand.Emerald
    RequestStatus.REJECTED -> Brand.Rose
    else -> Brand.Amber
}

fun dayStatusLabel(s: DayStatus) = when (s) {
    DayStatus.PRESENT -> L.t("حاضر", "Present")
    DayStatus.LATE -> L.t("متأخر", "Late")
    DayStatus.ABSENT -> L.t("غائب", "Absent")
    DayStatus.LEAVE -> L.t("إجازة", "Leave")
    DayStatus.WEEKEND -> L.t("عطلة", "Weekend")
    DayStatus.NOT_YET -> L.t("لم يسجل", "Not yet")
}

fun dayStatusColor(s: DayStatus): Color = when (s) {
    DayStatus.PRESENT -> Brand.Emerald
    DayStatus.LATE -> Brand.Amber
    DayStatus.ABSENT -> Brand.Rose
    DayStatus.LEAVE -> Brand.Sky
    DayStatus.WEEKEND -> Color(0xFF8B93AD)
    DayStatus.NOT_YET -> Color(0xFF8B93AD)
}

@Composable
fun RequestCard(r: EmployeeRequest, showName: Boolean, actions: @Composable () -> Unit = {}) {
    AppCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (showName) "${r.name} • ${requestTypeLabel(r.type)}" else requestTypeLabel(r.type),
                fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
            )
            Pill(requestStatusLabel(r.status), requestStatusColor(r.status))
        }
        if (r.type != RequestType.DEVICE_CHANGE && r.fromYmd > 0) {
            Spacer(Modifier.height(4.dp))
            val from = TimeUtils.fmtDate(TimeUtils.dateOf(r.fromYmd))
            val to = TimeUtils.fmtDate(TimeUtils.dateOf(r.toYmd))
            Text(if (r.fromYmd == r.toYmd) from else "$from → $to", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (r.reason.isNotBlank()) { Spacer(Modifier.height(6.dp)); Text(r.reason) }
        if (r.managerNote.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(L.t("ملاحظة المدير: ", "Manager note: ") + r.managerNote, color = MaterialTheme.colorScheme.primary)
        }
        actions()
    }
}

@Composable
fun AnnouncementsList(items: List<Announcement>, tz: Long, padding: PaddingValues, onDelete: ((Announcement) -> Unit)? = null) {
    if (items.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(padding)) { EmptyState(L.t("لا توجد إعلانات", "No announcements"), Icons.Outlined.Campaign) }
        return
    }
    LazyColumn(
        Modifier.fillMaxSize().padding(padding),
        contentPadding = ScreenPadding,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(items, key = { it.id }) { a ->
            AppCard {
                Text(a.title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(a.body)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    val date = a.createdAt?.let { TimeUtils.toLocal(it, tz) }
                    Text(
                        "${a.by} • ${date?.let { TimeUtils.fmtDate(it.toLocalDate()) + " " + TimeUtils.fmtTime(it) } ?: ""}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (onDelete != null) TextButton(onClick = { onDelete(a) }) { Text(L.t("حذف", "Delete"), color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
}
