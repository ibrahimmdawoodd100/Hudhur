package com.hudhur.manager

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.hudhur.core.data.Repo
import com.hudhur.core.data.Reports
import com.hudhur.core.data.userMessage
import com.hudhur.core.model.Branch
import com.hudhur.core.model.Company
import com.hudhur.core.model.Member
import com.hudhur.core.model.PunchType
import com.hudhur.core.ui.L
import com.hudhur.core.ui.components.Action
import com.hudhur.core.ui.components.AppCard
import com.hudhur.core.ui.components.ConfirmDialog
import com.hudhur.core.ui.components.DateField
import com.hudhur.core.ui.components.EmptyState
import com.hudhur.core.ui.components.Field
import com.hudhur.core.ui.components.KeyValue
import com.hudhur.core.ui.components.MonthSwitcher
import com.hudhur.core.ui.components.PasswordField
import com.hudhur.core.ui.components.Pill
import com.hudhur.core.ui.components.ScreenPadding
import com.hudhur.core.ui.components.SectionTitle
import com.hudhur.core.ui.components.SubScreen
import com.hudhur.core.ui.components.dayStatusColor
import com.hudhur.core.ui.components.dayStatusLabel
import com.hudhur.core.ui.theme.Brand
import com.hudhur.core.util.Share
import com.hudhur.core.util.TimeUtils
import kotlinx.coroutines.launch

@Composable
fun EmployeesScreen(vm: ManagerViewModel, co: Company, padding: PaddingValues, snackbar: SnackbarHostState, open: (String) -> Unit) {
    val employees by vm.employees.collectAsState()
    val branches by vm.branches.collectAsState()
    var query by remember { mutableStateOf("") }
    var filterBranch by remember { mutableStateOf<String?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val shown = employees.filter {
        (filterBranch == null || it.branchId == filterBranch) &&
            (query.isBlank() || it.name.contains(query, true) || it.employeeCode.contains(query, true) || it.username.contains(query, true))
    }
    val branchName = branches.associate { it.id to it.name }

    Box(Modifier.fillMaxSize().padding(padding)) {
        LazyColumn(contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                OutlinedTextField(
                    query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    placeholder = { Text(L.t("بحث بالاسم أو الرقم الوظيفي", "Search name or ID")) },
                )
            }
            if (branches.size > 1) item {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(filterBranch == null, { filterBranch = null }, { Text(L.t("الكل", "All")) })
                    branches.take(4).forEach { b -> FilterChip(filterBranch == b.id, { filterBranch = b.id }, { Text(b.name) }) }
                }
            }
            item {
                Text(
                    L.t("${employees.size} موظف • المقاعد ${co.employeeCount}/${co.maxEmployees}", "${employees.size} staff • seats ${co.employeeCount}/${co.maxEmployees}"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (shown.isEmpty()) item { EmptyState(L.t("لا يوجد موظفون", "No staff found"), Icons.Outlined.Group) }
            items(shown, key = { it.uid }) { e ->
                AppCard(onClick = { open(e.uid) }) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(e.name, fontWeight = FontWeight.Bold)
                            Text(
                                listOf(e.employeeCode, e.jobTitle, branchName[e.branchId] ?: L.t("بدون فرع", "No branch")).filter { it.isNotBlank() }.joinToString(" • "),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            if (!e.active) Pill(L.t("موقوف", "Disabled"), Brand.Rose)
                            if (e.allowRemote) Pill(L.t("عن بعد", "Remote"), Brand.Sky)
                            if (e.deviceId == null) Pill(L.t("بلا جهاز", "No device"), Brand.Amber)
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(80.dp)) }
        }
        ExtendedFloatingActionButton(
            onClick = { showAdd = true },
            icon = { Icon(Icons.Filled.PersonAdd, null) },
            text = { Text(L.t("موظف جديد", "Add staff")) },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }
    if (showAdd) EmployeeDialog(co, branches, null, onDismiss = { showAdd = false }) { msg -> scope.launch { snackbar.showSnackbar(msg) } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BranchPicker(branches: List<Branch>, selected: String, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }) {
        OutlinedTextField(
            value = branches.firstOrNull { it.id == selected }?.name ?: L.t("اختر الفرع", "Choose branch"),
            onValueChange = {}, readOnly = true, label = { Text(L.t("الفرع", "Branch")) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            branches.forEach { b -> DropdownMenuItem(text = { Text(b.name) }, onClick = { onSelect(b.id); open = false }) }
        }
    }
}

/** Add (existing == null) or edit an employee. */
@Composable
fun EmployeeDialog(co: Company, branches: List<Branch>, existing: Member?, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var username by remember { mutableStateOf(existing?.username.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf(existing?.employeeCode.orEmpty()) }
    var title by remember { mutableStateOf(existing?.jobTitle.orEmpty()) }
    var phone by remember { mutableStateOf(existing?.phone.orEmpty()) }
    var salary by remember { mutableStateOf(existing?.salary?.takeIf { it > 0 }?.toString().orEmpty()) }
    var branchId by remember { mutableStateOf(existing?.branchId ?: branches.firstOrNull()?.id.orEmpty()) }
    var remote by remember { mutableStateOf(existing?.allowRemote ?: false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val action = remember { Action({ error = it }, { busy = it }) }
    val isNew = existing == null
    val validUser = Regex("^[a-z0-9._-]{3,30}$").matches(username.trim().lowercase())

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) L.t("موظف جديد", "New employee") else L.t("تعديل الموظف", "Edit employee")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(name, { name = it }, L.t("الاسم الكامل *", "Full name *"))
                if (isNew) {
                    Field(username, { username = it.lowercase().trim() }, L.t("اسم المستخدم للدخول * (حروف إنجليزية)", "Login username * (a-z, 0-9)"))
                    PasswordField(password, { password = it }, L.t("كلمة المرور * (6+)", "Password * (6+)"))
                }
                Field(code, { code = it }, L.t("الرقم الوظيفي", "Employee ID"))
                Field(title, { title = it }, L.t("المسمى الوظيفي", "Job title"))
                Field(phone, { phone = it }, L.t("الجوال", "Phone"), keyboard = KeyboardType.Phone)
                Field(salary, { salary = it.filter { c -> c.isDigit() || c == '.' } }, L.t("الراتب الشهري (للتقارير)", "Monthly salary (for reports)"), keyboard = KeyboardType.Decimal)
                if (branches.isEmpty()) Text(L.t("أضف فرعًا أولًا من (المزيد ← الفروع)", "Add a branch first (More → Branches)"), color = MaterialTheme.colorScheme.error)
                else BranchPicker(branches, branchId) { branchId = it }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(remote, { remote = it })
                    Spacer(Modifier.width(8.dp))
                    Text(L.t("مسموح بالتسجيل عن بعد (خارج الفرع)", "Allow remote check-in"))
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(
                enabled = !busy && name.isNotBlank() && branchId.isNotBlank() && (!isNew || (validUser && password.length >= 6)),
                onClick = {
                    scope.launch {
                        val ok = action.run {
                            if (isNew) {
                                Repo.addEmployee(
                                    co.id,
                                    Repo.NewEmployee(name.trim(), username.trim(), password, code.trim(), title.trim(), phone.trim(), branchId, remote, salary.toDoubleOrNull() ?: 0.0),
                                )
                            } else {
                                Repo.updateEmployee(
                                    existing!!.uid,
                                    mapOf(
                                        "name" to name.trim(), "employeeCode" to code.trim(), "jobTitle" to title.trim(),
                                        "phone" to phone.trim(), "branchId" to branchId, "allowRemote" to remote,
                                        "salary" to (salary.toDoubleOrNull() ?: 0.0),
                                    ),
                                )
                            }
                        }
                        if (ok) {
                            onDone(
                                if (isNew) L.t("تمت إضافة $name — بيانات الدخول: $username", "$name added — login: $username")
                                else L.t("تم الحفظ", "Saved"),
                            )
                            onDismiss()
                        }
                    }
                },
            ) { Text(if (isNew) L.t("إضافة", "Add") else L.t("حفظ", "Save")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("إلغاء", "Cancel")) } },
    )
}

@Composable
fun EmployeeDetail(activity: FragmentActivity, vm: ManagerViewModel, co: Company, uid: String, snackbar: SnackbarHostState, onBack: () -> Unit) {
    val employees by vm.employees.collectAsState()
    val branches by vm.branches.collectAsState()
    val month by vm.month.collectAsState()
    val ym by vm.selectedYm.collectAsState()
    val requests by vm.requests.collectAsState()
    val e = employees.firstOrNull { it.uid == uid } ?: run { onBack(); return }
    val scope = rememberCoroutineScope()
    var edit by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<String?>(null) }
    var manual by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }

    val branch = branches.firstOrNull { it.id == e.branchId }
    val shift = branch?.shift ?: com.hudhur.core.model.Shift()
    val today = TimeUtils.localNow(co.tzOffsetMin).toLocalDate()
    val mine = month.filter { it.uid == uid }
    val summaries = Reports.summarize(mine, { shift }, co.tzOffsetMin)
    val totals = Reports.monthTotals(uid, ym, summaries, shift, requests, today)
    val byDay = summaries.associateBy { it.ymd }
    val first = TimeUtils.monthStart(ym)
    val days = generateSequence(first) { it.plusDays(1) }.takeWhile { it.monthValue == first.monthValue && !it.isAfter(today) }.toList().reversed()

    fun run(msg: String, block: suspend () -> Unit) {
        scope.launch {
            runCatching { block() }
                .onSuccess { toast = msg }
                .onFailure { toast = it.userMessage() }
        }
    }

    SubScreen(e.name, onBack) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                AppCard {
                    KeyValue(L.t("اسم المستخدم", "Username"), e.username)
                    KeyValue(L.t("الرقم الوظيفي", "Employee ID"), e.employeeCode.ifBlank { "—" })
                    KeyValue(L.t("المسمى", "Title"), e.jobTitle.ifBlank { "—" })
                    KeyValue(L.t("الجوال", "Phone"), e.phone.ifBlank { "—" })
                    KeyValue(L.t("الفرع", "Branch"), branch?.name ?: "—")
                    KeyValue(L.t("الجهاز", "Device"), if (e.deviceId == null) L.t("غير مربوط", "Not bound") else L.t("مربوط ✓", "Bound ✓"))
                    KeyValue(L.t("الحالة", "Status"), if (e.active) L.t("فعال", "Active") else L.t("موقوف", "Disabled"))
                    toast?.let { Spacer(Modifier.height(6.dp)); Text(it, color = MaterialTheme.colorScheme.primary) }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { edit = true }, Modifier.weight(1f)) { Text(L.t("تعديل", "Edit")) }
                    OutlinedButton(onClick = { manual = true }, Modifier.weight(1f)) { Text(L.t("تسجيل يدوي", "Manual punch")) }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = e.deviceId != null, onClick = { confirm = "device" }, modifier = Modifier.weight(1f)) { Text(L.t("فك ربط الجهاز", "Unbind device")) }
                    OutlinedButton(onClick = { confirm = "toggle" }, modifier = Modifier.weight(1f)) {
                        Text(if (e.active) L.t("إيقاف الحساب", "Disable") else L.t("تفعيل الحساب", "Enable"))
                    }
                }
                Spacer(Modifier.height(6.dp))
                TextButton(onClick = { confirm = "delete" }) { Text(L.t("حذف الموظف نهائيًا", "Delete employee"), color = MaterialTheme.colorScheme.error) }
            }
            item { MonthSwitcher(ym, { vm.selectedYm.value = it }, maxYm = TimeUtils.ym(today)) }
            item {
                AppCard {
                    KeyValue(L.t("أيام الحضور", "Present days"), totals.presentDays.toString())
                    KeyValue(L.t("أيام التأخير / الدقائق", "Late days / minutes"), "${totals.lateDays} / ${totals.lateMin}")
                    KeyValue(L.t("الغياب", "Absences"), totals.absentDays.toString())
                    KeyValue(L.t("الإجازات", "Leave days"), totals.leaveDays.toString())
                    KeyValue(L.t("ساعات العمل", "Hours worked"), TimeUtils.fmtDuration(totals.workedMin))
                }
            }
            item { SectionTitle(L.t("الأيام", "Days")) }
            items(days, key = { it.toString() }) { d ->
                val s = byDay[TimeUtils.ymd(d)]
                val st = Reports.status(uid, d, s, shift, requests, today)
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(TimeUtils.fmtDate(d))
                        if (s != null) Text(
                            "⬇ ${s.checkIn?.let { TimeUtils.fmtTime(it) } ?: "--"}   ⬆ ${s.checkOut?.let { TimeUtils.fmtTime(it) } ?: "--"}" +
                                (if (s.manual) L.t("  (يدوي)", "  (manual)") else "") + (if (s.remote) L.t("  (عن بعد)", "  (remote)") else ""),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Pill(dayStatusLabel(st), dayStatusColor(st))
                }
            }
            item {
                OutlinedButton(onClick = {
                    val rows = mutableListOf(listOf("date", "check_in", "check_out", "late_min", "early_leave_min", "worked", "manual", "status"))
                    days.reversed().forEach { d ->
                        val s = byDay[TimeUtils.ymd(d)]
                        rows += listOf(
                            d.toString(), s?.checkIn?.toLocalTime()?.withNano(0)?.toString() ?: "", s?.checkOut?.toLocalTime()?.withNano(0)?.toString() ?: "",
                            (s?.lateMin ?: 0).toString(), (s?.earlyLeaveMin ?: 0).toString(), TimeUtils.fmtDuration(s?.workedMin ?: 0),
                            if (s?.manual == true) "yes" else "", dayStatusLabel(Reports.status(uid, d, s, shift, requests, today)),
                        )
                    }
                    Share.csv(activity, "hudhur_${e.username}_$ym.csv", rows)
                }, modifier = Modifier.fillMaxWidth()) { Text(L.t("تصدير Excel (CSV)", "Export Excel (CSV)")) }
            }
        }
    }

    if (edit) EmployeeDialog(co, branches, e, onDismiss = { edit = false }) { toast = it }
    if (manual) ManualPunchDialog(co, e, onDismiss = { manual = false }) { toast = it }
    when (confirm) {
        "device" -> ConfirmDialog(
            L.t("فك ربط الجهاز", "Unbind device"),
            L.t("سيتمكن الموظف من ربط جهاز جديد عند أول تسجيل.", "The employee can bind a new phone on next check-in."),
            onConfirm = { run(L.t("تم فك الربط", "Device unbound")) { Repo.resetDevice(uid) } }, onDismiss = { confirm = null },
        )
        "toggle" -> ConfirmDialog(
            if (e.active) L.t("إيقاف الحساب", "Disable account") else L.t("تفعيل الحساب", "Enable account"),
            if (e.active) L.t("لن يتمكن الموظف من تسجيل الحضور.", "The employee will not be able to check in.") else L.t("سيعود الموظف للعمل.", "The employee can check in again."),
            onConfirm = { run(L.t("تم", "Done")) { Repo.updateEmployee(uid, mapOf("active" to !e.active)) } }, onDismiss = { confirm = null },
        )
        "delete" -> ConfirmDialog(
            L.t("حذف الموظف", "Delete employee"),
            L.t("سيُحذف حساب ${e.name} ويتحرر مقعده. تبقى سجلات الحضور السابقة في التقارير.", "${e.name}'s account is removed and the seat freed. Past attendance stays in reports."),
            danger = true,
            onConfirm = { scope.launch { runCatching { Repo.removeEmployee(co.id, uid) }.onSuccess { snackbar.showSnackbar(L.t("تم الحذف", "Deleted")); onBack() } } },
            onDismiss = { confirm = null },
        )
    }
}

@Composable
fun ManualPunchDialog(co: Company, e: Member, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    val today = TimeUtils.localNow(co.tzOffsetMin).toLocalDate()
    var date by remember { mutableStateOf(today) }
    var type by remember { mutableStateOf(PunchType.IN) }
    var time by remember { mutableStateOf("08:00") }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val action = remember { Action({ error = it }, { busy = it }) }
    val parsed = runCatching { java.time.LocalTime.parse(time) }.getOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L.t("تسجيل يدوي لـ ${e.name}", "Manual punch for ${e.name}")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(type == PunchType.IN, { type = PunchType.IN }, { Text(L.t("حضور", "In")) })
                    FilterChip(type == PunchType.OUT, { type = PunchType.OUT }, { Text(L.t("انصراف", "Out")) })
                }
                DateField(L.t("التاريخ", "Date"), date, { if (!it.isAfter(today)) date = it })
                Field(time, { time = it }, L.t("الوقت (HH:mm) مثل 08:15", "Time (HH:mm) e.g. 08:15"))
                Field(note, { note = it }, L.t("السبب (يظهر في السجل) *", "Reason (shown in log) *"))
                Text(L.t("يُسجل كتعديل يدوي باسمك ويظهر للموظف.", "Saved as a manual edit under your name, visible to the employee."), style = MaterialTheme.typography.bodySmall)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(enabled = !busy && parsed != null && note.isNotBlank(), onClick = {
                scope.launch {
                    val at = date.atTime(parsed!!).atZone(TimeUtils.zone(co.tzOffsetMin))
                    if (action.run { Repo.manualPunch(co.id, e, type, at, note.trim()) }) { onDone(L.t("تم التسجيل", "Saved")); onDismiss() }
                }
            }) { Text(L.t("حفظ", "Save")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("إلغاء", "Cancel")) } },
    )
}
