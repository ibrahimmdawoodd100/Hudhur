package com.hudhur.manager

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EventNote
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import com.hudhur.core.data.userMessage
import com.hudhur.core.model.Company
import com.hudhur.core.model.EmployeeRequest
import com.hudhur.core.model.RequestStatus
import com.hudhur.core.model.RequestType
import com.hudhur.core.ui.L
import com.hudhur.core.ui.components.AppCard
import com.hudhur.core.ui.components.EmptyState
import com.hudhur.core.ui.components.Field
import com.hudhur.core.ui.components.MonthSwitcher
import com.hudhur.core.ui.components.RequestCard
import com.hudhur.core.ui.components.ScreenPadding
import com.hudhur.core.ui.components.SectionTitle
import com.hudhur.core.ui.components.requestStatusLabel
import com.hudhur.core.ui.components.requestTypeLabel
import com.hudhur.core.ui.theme.Brand
import com.hudhur.core.util.Share
import com.hudhur.core.util.TimeUtils
import kotlinx.coroutines.launch

// ─────────────────────────── Requests ───────────────────────────

@Composable
fun RequestsScreen(vm: ManagerViewModel, co: Company, padding: PaddingValues, snackbar: SnackbarHostState) {
    val requests by vm.requests.collectAsState()
    var filter by remember { mutableStateOf(RequestStatus.PENDING) }
    var deciding by remember { mutableStateOf<Pair<EmployeeRequest, Boolean>?>(null) }
    val shown = requests.filter { filter == "all" || it.status == filter }

    LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(RequestStatus.PENDING, RequestStatus.APPROVED, RequestStatus.REJECTED, "all").forEach { s ->
                    FilterChip(filter == s, { filter = s }, {
                        Text(if (s == "all") L.t("الكل", "All") else requestStatusLabel(s) + if (s == RequestStatus.PENDING) " (${requests.count { it.status == s }})" else "")
                    })
                }
            }
        }
        if (shown.isEmpty()) item { EmptyState(L.t("لا توجد طلبات", "No requests"), Icons.Outlined.EventNote) }
        items(shown, key = { it.id }) { r ->
            RequestCard(r, showName = true) {
                r.createdAt?.let {
                    Text(TimeUtils.fmtDate(TimeUtils.toLocal(it, co.tzOffsetMin).toLocalDate()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (r.status == RequestStatus.PENDING) {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { deciding = r to true }, modifier = Modifier.weight(1f)) { Text(L.t("قبول", "Approve")) }
                        OutlinedButton(onClick = { deciding = r to false }, modifier = Modifier.weight(1f)) { Text(L.t("رفض", "Reject")) }
                    }
                }
            }
        }
    }
    deciding?.let { (r, approve) -> DecideDialog(co, r, approve, { deciding = null }, snackbar) }
}

@Composable
private fun DecideDialog(co: Company, r: EmployeeRequest, approve: Boolean, onDismiss: () -> Unit, snackbar: SnackbarHostState) {
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text((if (approve) L.t("قبول ", "Approve ") else L.t("رفض ", "Reject ")) + requestTypeLabel(r.type)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(r.name, fontWeight = FontWeight.Bold)
                if (approve && r.type == RequestType.DEVICE_CHANGE) {
                    Text(L.t("سيتم فك ربط الجهاز القديم ويُربط الجديد عند أول تسجيل.", "The old phone is unbound; the new one binds on next check-in."), color = Brand.Amber)
                }
                Field(note, { note = it }, L.t("ملاحظة للموظف (اختياري)", "Note to employee (optional)"))
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(enabled = !busy, onClick = {
                scope.launch {
                    busy = true
                    runCatching { Repo.decideRequest(co.id, r, approve, note.trim()) }
                        .onSuccess { onDismiss(); snackbar.showSnackbar(if (approve) L.t("تم القبول", "Approved") else L.t("تم الرفض", "Rejected")) }
                        .onFailure { error = it.userMessage() }
                    busy = false
                }
            }) { Text(L.t("تأكيد", "Confirm")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("إلغاء", "Cancel")) } },
    )
}

// ─────────────────────────── Reports & payroll ───────────────────────────

@Composable
fun ReportsScreen(activity: FragmentActivity, vm: ManagerViewModel, co: Company, padding: PaddingValues) {
    val ym by vm.selectedYm.collectAsState()
    val month by vm.month.collectAsState()
    val employees by vm.employees.collectAsState()
    val members by vm.members.collectAsState()
    val branches by vm.branches.collectAsState()
    val requests by vm.requests.collectAsState()
    val today = TimeUtils.localNow(co.tzOffsetMin).toLocalDate()
    val shiftOf = Reports.shiftResolver(members, branches)
    val summaries = Reports.summarize(month, shiftOf, co.tzOffsetMin)
    val rows = employees.map { e ->
        val t = Reports.monthTotals(e.uid, ym, summaries, shiftOf(e.uid), requests, today)
        // simple payroll estimate: daily rate = salary / 30, minute rate = daily / shift minutes
        val shift = shiftOf(e.uid)
        val shiftMin = java.time.Duration.between(TimeUtils.parseHm(shift.start), TimeUtils.parseHm(shift.end)).toMinutes().coerceAtLeast(60)
        val daily = e.salary / 30.0
        val deduction = t.absentDays * daily + (t.lateMin + t.earlyLeaveMin) * (daily / shiftMin)
        Triple(e, t, deduction)
    }

    LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { MonthSwitcher(ym, { vm.selectedYm.value = it }, maxYm = TimeUtils.ym(today)) }
        item {
            val totLate = rows.sumOf { it.second.lateMin }
            val totAbs = rows.sumOf { it.second.absentDays }
            val totPresent = rows.sumOf { it.second.presentDays }
            AppCard {
                Text(L.t("ملخص الشركة", "Company summary"), fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Big(L.t("أيام حضور", "Present days"), totPresent.toString(), Brand.Emerald)
                    Big(L.t("دقائق تأخير", "Late min"), totLate.toString(), Brand.Amber)
                    Big(L.t("أيام غياب", "Absences"), totAbs.toString(), Brand.Rose)
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val csv = mutableListOf(listOf("name", "employee_id", "present_days", "late_days", "late_min", "early_leave_min", "absent_days", "leave_days", "hours", "salary", "est_deduction", "est_net"))
                    rows.forEach { (e, t, d) ->
                        csv += listOf(
                            e.name, e.employeeCode, t.presentDays.toString(), t.lateDays.toString(), t.lateMin.toString(),
                            t.earlyLeaveMin.toString(), t.absentDays.toString(), t.leaveDays.toString(), TimeUtils.fmtDuration(t.workedMin),
                            "%.2f".format(e.salary), "%.2f".format(d), "%.2f".format((e.salary - d).coerceAtLeast(0.0)),
                        )
                    }
                    Share.csv(activity, "hudhur_summary_$ym.csv", csv)
                }, modifier = Modifier.weight(1f)) { Icon(Icons.Outlined.FileDownload, null); Text(L.t(" الملخص", " Summary")) }
                OutlinedButton(onClick = {
                    val csv = mutableListOf(listOf("date", "name", "type", "time", "lat", "lng", "accuracy_m", "remote", "manual", "note"))
                    month.sortedWith(compareBy({ it.ymd }, { it.name })).forEach { r ->
                        csv += listOf(
                            r.ymd.toString(), r.name, r.type, r.at?.let { TimeUtils.toLocal(it, co.tzOffsetMin).toLocalTime().withNano(0).toString() } ?: "",
                            "%.6f".format(r.lat), "%.6f".format(r.lng), r.accuracyM.toInt().toString(), r.remote.toString(), r.manual.toString(), r.note,
                        )
                    }
                    Share.csv(activity, "hudhur_punches_$ym.csv", csv)
                }, modifier = Modifier.weight(1f)) { Icon(Icons.Outlined.FileDownload, null); Text(L.t(" الحركات", " Punches")) }
            }
        }
        item { SectionTitle(L.t("حسب الموظف", "By employee")) }
        if (rows.isEmpty()) item { EmptyState(L.t("لا يوجد موظفون", "No staff")) }
        items(rows.sortedByDescending { it.second.lateMin }, key = { it.first.uid }) { (e, t, d) ->
            AppCard {
                Text(e.name, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    Small(L.t("حضور", "Present"), t.presentDays.toString())
                    Small(L.t("تأخير", "Late"), "${t.lateDays}/${t.lateMin}د")
                    Small(L.t("خروج مبكر", "Early"), "${t.earlyLeaveMin}د")
                    Small(L.t("غياب", "Absent"), t.absentDays.toString())
                    Small(L.t("إجازة", "Leave"), t.leaveDays.toString())
                    Small(L.t("ساعات", "Hours"), TimeUtils.fmtDuration(t.workedMin))
                }
                if (e.salary > 0) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        L.t("خصم تقديري: %.2f • الصافي: %.2f", "Est. deduction: %.2f • Net: %.2f").format(d, (e.salary - d).coerceAtLeast(0.0)),
                        color = if (d > 0) Brand.Rose else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun Big(label: String, value: String, color: androidx.compose.ui.graphics.Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = color, fontWeight = FontWeight.Black, style = MaterialTheme.typography.headlineSmall)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Small(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
