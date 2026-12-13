package com.hudhur.manager

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.EventNote
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.BeachAccess
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hudhur.core.data.DayStatus
import com.hudhur.core.data.Reports
import com.hudhur.core.model.Company
import com.hudhur.core.model.CompanyStatus
import com.hudhur.core.model.PunchType
import com.hudhur.core.model.RequestStatus
import com.hudhur.core.ui.L
import com.hudhur.core.ui.components.AppCard
import com.hudhur.core.ui.components.BlockedScreen
import com.hudhur.core.ui.components.EmptyState
import com.hudhur.core.ui.components.Loading
import com.hudhur.core.ui.components.LoginScreen
import com.hudhur.core.ui.components.Pill
import com.hudhur.core.ui.components.ScreenPadding
import com.hudhur.core.ui.components.SectionTitle
import com.hudhur.core.ui.components.StatCard
import com.hudhur.core.ui.components.StatRow
import com.hudhur.core.ui.components.Tab
import com.hudhur.core.ui.components.TabScaffold
import com.hudhur.core.ui.components.dayStatusColor
import com.hudhur.core.ui.components.dayStatusLabel
import com.hudhur.core.ui.theme.Brand
import com.hudhur.core.util.TimeUtils
import kotlinx.coroutines.delay

/** Sub-screens opened on top of the tabs. */
sealed interface Sub {
    data class Employee(val uid: String) : Sub
    data object Branches : Sub
    data object Announcements : Sub
    data object CompanySettings : Sub
}

@Composable
fun ManagerApp(activity: FragmentActivity, vm: ManagerViewModel = viewModel()) {
    val auth by vm.auth.collectAsState()
    when (val a = auth) {
        MAuth.Checking -> Loading()
        MAuth.SignedOut -> LoginScreen(
            appName = L.t("حضور • المدير", "Hudhur Manager"),
            tagline = L.t("لوحة تحكم الحضور والموارد البشرية", "Attendance & HR control center"),
            onLogin = { u, p -> vm.signIn(u, p) },
        )
        is MAuth.Error -> BlockedScreen(L.t("تعذر الاتصال", "Connection problem"), a.message) { vm.signOut() }
        is MAuth.Ready -> Shell(activity, vm, a)
    }
}

@Composable
private fun Shell(activity: FragmentActivity, vm: ManagerViewModel, me: MAuth.Ready) {
    val company by vm.company.collectAsState()
    val requests by vm.requests.collectAsState()
    var tab by rememberSaveable { mutableStateOf("dash") }
    var sub by remember { mutableStateOf<Sub?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val co = company ?: run { Loading(); return }

    LaunchedEffect(co.tzOffsetMin) { while (true) { vm.refreshToday(co.tzOffsetMin); delay(60_000) } }

    if (co.status != CompanyStatus.ACTIVE) {
        BlockedScreen(L.t("اشتراك الشركة موقوف", "Subscription suspended"), L.t("تواصل مع مزود الخدمة لإعادة التفعيل", "Contact your provider to reactivate")) { vm.signOut() }
        return
    }

    BackHandler(enabled = sub != null) { sub = null }
    when (val s = sub) {
        is Sub.Employee -> { EmployeeDetail(activity, vm, co, s.uid, snackbar) { sub = null }; return }
        Sub.Branches -> { BranchesScreen(activity, vm, co) { sub = null }; return }
        Sub.Announcements -> { AnnouncementsScreen(vm, co, me) { sub = null }; return }
        Sub.CompanySettings -> { CompanyScreen(vm, co) { sub = null }; return }
        null -> {}
    }

    val pending = requests.count { it.status == RequestStatus.PENDING }
    val tabs = listOf(
        Tab("dash", L.t("اليوم", "Today"), Icons.Outlined.Dashboard),
        Tab("emps", L.t("الموظفون", "Staff"), Icons.Outlined.Group),
        Tab("reqs", L.t("الطلبات", "Requests"), Icons.Outlined.EventNote, badge = pending),
        Tab("reports", L.t("التقارير", "Reports"), Icons.Outlined.Assessment),
        Tab("more", L.t("المزيد", "More"), Icons.Outlined.Menu),
    )
    TabScaffold(
        title = co.name, subtitle = me.name, tabs = tabs, selected = tab, onSelect = { tab = it }, snackbar = snackbar,
    ) { padding ->
        when (tab) {
            "dash" -> Dashboard(vm, co, padding) { sub = Sub.Employee(it) }
            "emps" -> EmployeesScreen(vm, co, padding, snackbar) { sub = Sub.Employee(it) }
            "reqs" -> RequestsScreen(vm, co, padding, snackbar)
            "reports" -> ReportsScreen(activity, vm, co, padding)
            "more" -> MoreScreen(vm, co, padding) { sub = it }
        }
    }
}

@Composable
private fun Dashboard(vm: ManagerViewModel, co: Company, padding: PaddingValues, open: (String) -> Unit) {
    val employees by vm.employees.collectAsState()
    val today by vm.today.collectAsState()
    val requests by vm.requests.collectAsState()
    val branches by vm.branches.collectAsState()
    val members by vm.members.collectAsState()
    val todayDate = TimeUtils.localNow(co.tzOffsetMin).toLocalDate()
    val shiftOf = Reports.shiftResolver(members, branches)
    val summaries = Reports.summarize(today, shiftOf, co.tzOffsetMin).associateBy { it.uid }
    val active = employees.filter { it.active }
    val statuses = active.associate { it.uid to Reports.status(it.uid, todayDate, summaries[it.uid], shiftOf(it.uid), requests, todayDate) }
    fun count(vararg s: DayStatus) = statuses.values.count { it in s }
    val shiftStarted = active.isNotEmpty()

    LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text(TimeUtils.fmtDate(todayDate), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            StatRow {
                StatCard(L.t("حاضر", "Present"), count(DayStatus.PRESENT, DayStatus.LATE).toString(), Brand.Emerald, Icons.Outlined.CheckCircle, Modifier.weight(1f))
                StatCard(L.t("متأخر", "Late"), count(DayStatus.LATE).toString(), Brand.Amber, Icons.Outlined.Timer, Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            StatRow {
                StatCard(L.t("لم يسجل", "Not in"), count(DayStatus.NOT_YET, DayStatus.ABSENT).toString(), Brand.Rose, Icons.Outlined.Cancel, Modifier.weight(1f))
                StatCard(L.t("إجازة", "On leave"), count(DayStatus.LEAVE).toString(), Brand.Sky, Icons.Outlined.BeachAccess, Modifier.weight(1f))
                StatCard(L.t("طلبات", "Pending"), requests.count { it.status == RequestStatus.PENDING }.toString(), Brand.Indigo, Icons.Outlined.HourglassEmpty, Modifier.weight(1f))
            }
        }
        item { SubscriptionCard(co) }
        if (shiftStarted) {
            item {
                val ratio = if (active.isEmpty()) 0f else count(DayStatus.PRESENT, DayStatus.LATE).toFloat() / active.size
                AppCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(L.t("نسبة الحضور اليوم", "Attendance rate today"), fontWeight = FontWeight.Bold)
                        Text("${(ratio * 100).toInt()}%", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(progress = { ratio }, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        item { SectionTitle(L.t("الحالة المباشرة", "Live status")) }
        if (active.isEmpty()) item { EmptyState(L.t("أضف موظفين من تبويب الموظفون", "Add staff from the Staff tab")) }
        items(active.sortedBy { statuses[it.uid]?.ordinal ?: 0 }, key = { it.uid }) { e ->
            val st = statuses[e.uid] ?: DayStatus.NOT_YET
            val s = summaries[e.uid]
            AppCard(onClick = { open(e.uid) }) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text(e.name, fontWeight = FontWeight.SemiBold)
                        val line = buildString {
                            s?.checkIn?.let { append("⬇ ${TimeUtils.fmtTime(it)}  ") }
                            s?.checkOut?.let { append("⬆ ${TimeUtils.fmtTime(it)}  ") }
                            if ((s?.lateMin ?: 0) > 0) append(L.t("تأخير ${s!!.lateMin}د", "${s!!.lateMin}m late"))
                        }
                        if (line.isNotBlank()) Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Pill(dayStatusLabel(st), dayStatusColor(st))
                }
            }
        }
        item { SectionTitle(L.t("آخر الحركات", "Latest activity")) }
        val feed = today.sortedByDescending { it.at?.seconds ?: 0 }.take(15)
        if (feed.isEmpty()) item { EmptyState(L.t("لا توجد حركات اليوم بعد", "No activity yet today")) }
        items(feed, key = { "f" + it.id }) { r ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${if (r.type == PunchType.IN) "🟢" else "🔵"} ${r.name}")
                Text(TimeUtils.fmtTs(r.at, co.tzOffsetMin), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun SubscriptionCard(co: Company) {
    val days = TimeUtils.daysUntil(co.expiresAt)
    AppCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(L.t("الاشتراك: ", "Plan: ") + co.plan.uppercase(), fontWeight = FontWeight.Bold)
            when {
                co.isExpired -> Pill(L.t("منتهي", "Expired"), Brand.Rose)
                days <= 7 -> Pill(L.t("ينتهي خلال $days يوم", "$days days left"), Brand.Amber)
                else -> Pill(L.t("فعال • $days يوم", "Active • $days days"), Brand.Emerald)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(L.t("المقاعد المستخدمة: ${co.employeeCount} من ${co.maxEmployees}", "Seats used: ${co.employeeCount} of ${co.maxEmployees}"))
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(
            progress = { if (co.maxEmployees == 0L) 0f else co.employeeCount.toFloat() / co.maxEmployees },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
