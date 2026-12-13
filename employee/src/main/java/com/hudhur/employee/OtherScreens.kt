package com.hudhur.employee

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.EventNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.hudhur.core.data.Repo
import com.hudhur.core.data.Reports
import com.hudhur.core.model.Company
import com.hudhur.core.model.Member
import com.hudhur.core.model.RequestStatus
import com.hudhur.core.model.RequestType
import com.hudhur.core.model.Shift
import com.hudhur.core.ui.L
import com.hudhur.core.ui.components.Action
import com.hudhur.core.ui.components.AppCard
import com.hudhur.core.ui.components.DateField
import com.hudhur.core.ui.components.EmptyState
import com.hudhur.core.ui.components.Field
import com.hudhur.core.ui.components.KeyValue
import com.hudhur.core.ui.components.MonthSwitcher
import com.hudhur.core.ui.components.PasswordField
import com.hudhur.core.ui.components.Pill
import com.hudhur.core.ui.components.RequestCard
import com.hudhur.core.ui.components.ScreenPadding
import com.hudhur.core.ui.components.SectionTitle
import com.hudhur.core.ui.components.dayStatusColor
import com.hudhur.core.ui.components.dayStatusLabel
import com.hudhur.core.ui.components.requestTypeLabel
import com.hudhur.core.ui.theme.Brand
import com.hudhur.core.util.Device
import com.hudhur.core.util.TimeUtils
import kotlinx.coroutines.launch

// ─────────────────────────── History ───────────────────────────

@Composable
fun HistoryScreen(vm: EmployeeViewModel, co: Company, padding: PaddingValues) {
    val ym by vm.selectedYm.collectAsState()
    val records by vm.monthRecords.collectAsState()
    val requests by vm.requests.collectAsState()
    val branch by vm.myBranch.collectAsState()
    val member by vm.member.collectAsState()
    val shift = branch?.shift ?: Shift()
    val today = TimeUtils.localNow(co.tzOffsetMin).toLocalDate()
    val summaries = Reports.summarize(records, { shift }, co.tzOffsetMin).associateBy { it.ymd }

    // every day of the month up to today, newest first
    val first = TimeUtils.monthStart(ym)
    val days = generateSequence(first) { it.plusDays(1) }
        .takeWhile { it.monthValue == first.monthValue && !it.isAfter(today) }
        .toList().reversed()
    val totals = Reports.monthTotals(member?.uid.orEmpty(), ym, summaries.values.toList(), shift, requests, today)

    LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { MonthSwitcher(ym, { vm.selectedYm.value = it }, maxYm = TimeUtils.ym(today)) }
        item {
            AppCard {
                KeyValue(L.t("أيام الحضور", "Days present"), totals.presentDays.toString())
                KeyValue(L.t("أيام التأخير", "Late days"), totals.lateDays.toString())
                KeyValue(L.t("إجمالي التأخير", "Total late"), "${totals.lateMin} ${L.t("دقيقة", "min")}")
                KeyValue(L.t("خروج مبكر", "Early leave"), "${totals.earlyLeaveMin} ${L.t("دقيقة", "min")}")
                KeyValue(L.t("الغياب", "Absences"), totals.absentDays.toString())
                KeyValue(L.t("ساعات العمل", "Hours worked"), TimeUtils.fmtDuration(totals.workedMin))
            }
        }
        if (days.isEmpty()) item { EmptyState(L.t("لا توجد بيانات لهذا الشهر", "No data for this month")) }
        items(days, key = { it.toString() }) { d ->
            val s = summaries[TimeUtils.ymd(d)]
            val status = Reports.status(member?.uid.orEmpty(), d, s, shift, requests, today)
            AppCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(TimeUtils.fmtDate(d), fontWeight = FontWeight.SemiBold)
                    Pill(dayStatusLabel(status), dayStatusColor(status))
                }
                if (s != null) {
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("⬇ ${s.checkIn?.let { TimeUtils.fmtTime(it) } ?: "--"}")
                        Text("⬆ ${s.checkOut?.let { TimeUtils.fmtTime(it) } ?: "--"}")
                        Text("⏱ ${TimeUtils.fmtDuration(s.workedMin)}")
                    }
                    if (s.lateMin > 0) Text(L.t("تأخير ${s.lateMin} دقيقة", "${s.lateMin} min late"), color = Brand.Amber)
                    if (s.manual) Text(L.t("تم التعديل من المدير", "Edited by manager"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

// ─────────────────────────── Requests ───────────────────────────

@Composable
fun RequestsScreen(vm: EmployeeViewModel, co: Company, m: Member, padding: PaddingValues, snackbar: SnackbarHostState) {
    val requests by vm.requests.collectAsState()
    var showNew by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Box(Modifier.fillMaxSize().padding(padding)) {
        if (requests.isEmpty()) EmptyState(L.t("لا توجد طلبات بعد", "No requests yet"), Icons.Outlined.EventNote)
        LazyColumn(contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(requests, key = { it.id }) { r ->
                RequestCard(r, showName = false) {
                    if (r.status == RequestStatus.PENDING) {
                        TextButton(onClick = {
                            scope.launch {
                                runCatching { Repo.cancelRequest(co.id, r.id) }
                                    .onSuccess { snackbar.showSnackbar(L.t("تم إلغاء الطلب", "Request cancelled")) }
                            }
                        }) { Text(L.t("إلغاء الطلب", "Cancel request"), color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
            item { Spacer(Modifier.height(80.dp)) }
        }
        ExtendedFloatingActionButton(
            onClick = { showNew = true },
            icon = { Icon(Icons.Filled.Add, null) },
            text = { Text(L.t("طلب جديد", "New request")) },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }
    if (showNew) NewRequestDialog(co, m, initialType = RequestType.LEAVE, onDismiss = { showNew = false }) {
        scope.launch { snackbar.showSnackbar(L.t("تم إرسال الطلب للمدير", "Request sent to your manager")) }
    }
}

@Composable
fun NewRequestDialog(co: Company, m: Member, initialType: String, onDismiss: () -> Unit, onSent: () -> Unit) {
    val today = TimeUtils.localNow(co.tzOffsetMin).toLocalDate()
    var type by remember { mutableStateOf(initialType) }
    var from by remember { mutableStateOf(today) }
    var to by remember { mutableStateOf(today) }
    var reason by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val action = remember { Action({ error = it }, { busy = it }) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L.t("طلب جديد", "New request")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(RequestType.LEAVE, RequestType.PERMISSION, RequestType.EXCUSE).forEach { t ->
                        FilterChip(selected = type == t, onClick = { type = t }, label = { Text(requestTypeLabel(t)) })
                    }
                }
                if (type != RequestType.DEVICE_CHANGE) {
                    DateField(L.t("من", "From"), from, { from = it; if (to.isBefore(it)) to = it })
                    if (type == RequestType.LEAVE) DateField(L.t("إلى", "To"), to, { to = if (it.isBefore(from)) from else it })
                }
                Field(reason, { reason = it }, L.t("السبب / التفاصيل", "Reason / details"), singleLine = false, minLines = 3)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(enabled = !busy && reason.isNotBlank(), onClick = {
                scope.launch {
                    val end = if (type == RequestType.LEAVE) to else from
                    val ok = action.run {
                        Repo.submitRequest(co.id, m.name, type, TimeUtils.ymd(from), TimeUtils.ymd(end), reason.trim())
                    }
                    if (ok) { onSent(); onDismiss() }
                }
            }) { Text(L.t("إرسال", "Send")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("إلغاء", "Cancel")) } },
    )
}

// ─────────────────────────── Profile ───────────────────────────

@Composable
fun ProfileScreen(activity: FragmentActivity, vm: EmployeeViewModel, co: Company, m: Member, padding: PaddingValues, snackbar: SnackbarHostState) {
    val branch by vm.myBranch.collectAsState()
    val requests by vm.requests.collectAsState()
    val scope = rememberCoroutineScope()
    var showPwd by remember { mutableStateOf(false) }
    val thisDevice = remember { Device.id(activity) }
    val pendingDevice = requests.any { it.type == RequestType.DEVICE_CHANGE && it.status == RequestStatus.PENDING }

    Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AppCard {
            Text(m.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(m.jobTitle.ifBlank { "—" }, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            KeyValue(L.t("الرقم الوظيفي", "Employee ID"), m.employeeCode.ifBlank { "—" })
            KeyValue(L.t("اسم المستخدم", "Username"), m.username)
            KeyValue(L.t("الفرع", "Branch"), branch?.name ?: "—")
            KeyValue(L.t("الدوام", "Shift"), branch?.shift?.let { "${it.start} - ${it.end}" } ?: "—")
            KeyValue(L.t("الشركة", "Company"), co.name)
        }
        SectionTitle(L.t("الجهاز", "Device"))
        AppCard {
            val (label, color) = when (m.deviceId) {
                null -> L.t("لم يُربط بعد — سيُربط عند أول تسجيل حضور", "Not bound yet — binds on first check-in") to Brand.Amber
                thisDevice -> L.t("هذا الجهاز مربوط بحسابك ✓", "This phone is bound to your account ✓") to Brand.Emerald
                else -> L.t("حسابك مربوط بجهاز آخر", "Your account is bound to another phone") to Brand.Rose
            }
            Pill(label, color)
            if (m.deviceId != null && m.deviceId != thisDevice) {
                Spacer(Modifier.height(10.dp))
                OutlinedButton(enabled = !pendingDevice, onClick = {
                    scope.launch {
                        runCatching {
                            val d = TimeUtils.ymd(TimeUtils.localNow(co.tzOffsetMin).toLocalDate())
                            Repo.submitRequest(co.id, m.name, RequestType.DEVICE_CHANGE, d, d, L.t("نقل الحساب إلى جهاز جديد", "Move account to a new phone"))
                        }.onSuccess { snackbar.showSnackbar(L.t("تم إرسال طلب تغيير الجهاز", "Device change requested")) }
                    }
                }) { Text(if (pendingDevice) L.t("الطلب قيد المراجعة", "Request pending") else L.t("طلب نقل الحساب لهذا الجهاز", "Request moving to this phone")) }
            }
        }
        SectionTitle(L.t("الأمان", "Security"))
        OutlinedButton(onClick = { showPwd = true }, modifier = Modifier.fillMaxWidth()) { Text(L.t("تغيير كلمة المرور", "Change password")) }
        Button(onClick = { vm.signOut() }, modifier = Modifier.fillMaxWidth()) { Text(L.t("تسجيل الخروج", "Sign out")) }
    }
    if (showPwd) ChangePasswordDialog(onDismiss = { showPwd = false }) {
        scope.launch { snackbar.showSnackbar(L.t("تم تغيير كلمة المرور", "Password changed")) }
    }
}

@Composable
fun ChangePasswordDialog(onDismiss: () -> Unit, onDone: () -> Unit) {
    var current by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val action = remember { Action({ error = it }, { busy = it }) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L.t("تغيير كلمة المرور", "Change password")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PasswordField(current, { current = it }, L.t("كلمة المرور الحالية", "Current password"))
                PasswordField(new, { new = it }, L.t("كلمة المرور الجديدة", "New password"))
                PasswordField(confirm, { confirm = it }, L.t("تأكيد كلمة المرور", "Confirm password"))
                if (confirm.isNotEmpty() && confirm != new) Text(L.t("غير متطابقة", "Does not match"), color = MaterialTheme.colorScheme.error)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(enabled = !busy && new.length >= 6 && new == confirm && current.isNotEmpty(), onClick = {
                scope.launch { if (action.run { Repo.changePassword(current, new) }) { onDone(); onDismiss() } }
            }) { Text(L.t("حفظ", "Save")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("إلغاء", "Cancel")) } },
    )
}
