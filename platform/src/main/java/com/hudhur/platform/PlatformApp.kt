package com.hudhur.platform

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Apartment
import androidx.compose.material.icons.outlined.AttachMoney
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hudhur.core.data.Repo
import com.hudhur.core.data.userMessage
import com.hudhur.core.model.Company
import com.hudhur.core.model.CompanyStatus
import com.hudhur.core.model.Member
import com.hudhur.core.model.Payment
import com.hudhur.core.model.Plans
import com.hudhur.core.ui.L
import com.hudhur.core.ui.components.Action
import com.hudhur.core.ui.components.AppCard
import com.hudhur.core.ui.components.ConfirmDialog
import com.hudhur.core.ui.components.EmptyState
import com.hudhur.core.ui.components.Field
import com.hudhur.core.ui.components.KeyValue
import com.hudhur.core.ui.components.Loading
import com.hudhur.core.ui.components.LoginScreen
import com.hudhur.core.ui.components.PasswordField
import com.hudhur.core.ui.components.Pill
import com.hudhur.core.ui.components.ScreenPadding
import com.hudhur.core.ui.components.SectionTitle
import com.hudhur.core.ui.components.StatCard
import com.hudhur.core.ui.components.StatRow
import com.hudhur.core.ui.components.SubScreen
import com.hudhur.core.ui.components.Tab
import com.hudhur.core.ui.components.TabScaffold
import com.hudhur.core.ui.theme.Brand
import com.hudhur.core.util.Share
import com.hudhur.core.util.TimeUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// ─────────────────────────── ViewModel ───────────────────────────

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PlatformViewModel : ViewModel() {
    /** null = checking, false = signed out, true = signed in as platform admin */
    val signedIn = MutableStateFlow<Boolean?>(null)

    private fun <T> live(initial: T, f: () -> kotlinx.coroutines.flow.Flow<T>): StateFlow<T> =
        signedIn.flatMapLatest { if (it == true) f().catch { emit(initial) } else emptyFlow() }
            .stateIn(viewModelScope, SharingStarted.Eagerly, initial)

    val companies: StateFlow<List<Company>> = live(emptyList()) { Repo.companiesFlow().map { l -> l.sortedBy { it.name } } }
    val payments: StateFlow<List<Payment>> = live(emptyList()) { Repo.paymentsFlow() }
    val managers: StateFlow<List<Member>> = live(emptyList()) { Repo.managersFlow() }

    init {
        viewModelScope.launch {
            signedIn.value = Repo.uid != null && runCatching { Repo.isPlatformAdmin() }.getOrDefault(false)
        }
    }

    suspend fun signIn(email: String, pass: String) { Repo.signInPlatform(email, pass); signedIn.value = true }
    fun signOut() { Repo.signOut(); signedIn.value = false }
}

// ─────────────────────────── App shell ───────────────────────────

@Composable
fun PlatformApp(activity: FragmentActivity, vm: PlatformViewModel = viewModel()) {
    when (vm.signedIn.collectAsState().value) {
        null -> Loading()
        false -> LoginScreen(
            appName = L.t("حضور • المنصة", "Hudhur Platform"),
            tagline = L.t("إدارة الشركات والاشتراكات والإيرادات", "Companies, subscriptions & revenue"),
            usernameLabel = L.t("البريد الإلكتروني", "E-mail"),
            onLogin = { u, p -> vm.signIn(u, p) },
        )
        true -> Shell(activity, vm)
    }
}

@Composable
private fun Shell(activity: FragmentActivity, vm: PlatformViewModel) {
    var tab by rememberSaveable { mutableStateOf("overview") }
    var openCompany by remember { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val companies by vm.companies.collectAsState()

    BackHandler(enabled = openCompany != null) { openCompany = null }
    openCompany?.let { id ->
        val c = companies.firstOrNull { it.id == id }
        if (c != null) { CompanyDetail(vm, c) { openCompany = null }; return }
    }

    val expiring = companies.count { !it.isExpired && TimeUtils.daysUntil(it.expiresAt) <= 7 }
    TabScaffold(
        title = L.t("منصة حضور", "Hudhur Platform"), subtitle = null,
        tabs = listOf(
            Tab("overview", L.t("نظرة عامة", "Overview"), Icons.Outlined.Insights),
            Tab("companies", L.t("الشركات", "Companies"), Icons.Outlined.Apartment, badge = expiring),
            Tab("payments", L.t("المدفوعات", "Payments"), Icons.Outlined.ReceiptLong),
        ),
        selected = tab, onSelect = { tab = it }, snackbar = snackbar,
        actions = { TextButton(onClick = { vm.signOut() }) { Text(L.t("خروج", "Sign out")) } },
    ) { padding ->
        when (tab) {
            "overview" -> Overview(vm, padding) { openCompany = it }
            "companies" -> CompaniesScreen(vm, padding, snackbar) { openCompany = it }
            "payments" -> PaymentsScreen(activity, vm, padding)
        }
    }
}

// ─────────────────────────── Overview ───────────────────────────

@Composable
private fun Overview(vm: PlatformViewModel, padding: PaddingValues, open: (String) -> Unit) {
    val companies by vm.companies.collectAsState()
    val payments by vm.payments.collectAsState()
    val now = java.time.LocalDate.now()
    val thisMonth = payments.filter { p ->
        p.createdAt?.toDate()?.let { d -> java.time.Instant.ofEpochMilli(d.time).atZone(java.time.ZoneId.systemDefault()).toLocalDate().let { it.year == now.year && it.month == now.month } } == true
    }
    val active = companies.filter { it.isUsable }
    // Monthly recurring revenue estimate from current plans
    val mrr = active.sumOf { Plans.byKey(it.plan).monthlyPrice }
    val seats = companies.sumOf { it.employeeCount }
    val expiringSoon = companies.filter { !it.isExpired && TimeUtils.daysUntil(it.expiresAt) <= 7 }.sortedBy { it.expiresAt?.seconds }

    LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            StatRow {
                StatCard(L.t("شركات فعالة", "Active companies"), "${active.size}/${companies.size}", Brand.Emerald, Icons.Outlined.Apartment, Modifier.weight(1f))
                StatCard(L.t("موظفون", "Employees"), seats.toString(), Brand.Indigo, Icons.Outlined.Group, Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            StatRow {
                StatCard(L.t("الإيراد الشهري المتوقع", "Est. MRR"), "$%.0f".format(mrr), Brand.Amber, Icons.Outlined.AttachMoney, Modifier.weight(1f))
                StatCard(L.t("محصّل هذا الشهر", "Collected this month"), "%.0f".format(thisMonth.sumOf { it.amount }), Brand.Sky, Icons.Outlined.ReceiptLong, Modifier.weight(1f))
            }
        }
        item { SectionTitle(L.t("تنتهي خلال 7 أيام", "Expiring within 7 days")) }
        if (expiringSoon.isEmpty()) item { Text(L.t("لا يوجد", "None"), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(expiringSoon, key = { "e" + it.id }) { c -> CompanyRow(c) { open(c.id) } }
        item { SectionTitle(L.t("منتهية أو موقوفة", "Expired or suspended")) }
        val bad = companies.filter { !it.isUsable }
        if (bad.isEmpty()) item { Text(L.t("لا يوجد", "None"), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(bad, key = { "b" + it.id }) { c -> CompanyRow(c) { open(c.id) } }
    }
}

@Composable
private fun CompanyRow(c: Company, onClick: () -> Unit) {
    AppCard(onClick = onClick) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(c.name, fontWeight = FontWeight.Bold)
                Text(
                    "${c.plan.uppercase()} • ${c.employeeCount}/${c.maxEmployees} " + L.t("موظف", "staff"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val days = TimeUtils.daysUntil(c.expiresAt)
            when {
                c.status == CompanyStatus.SUSPENDED -> Pill(L.t("موقوفة", "Suspended"), Brand.Rose)
                c.isExpired -> Pill(L.t("منتهية", "Expired"), Brand.Rose)
                days <= 7 -> Pill(L.t("$days يوم", "$days d"), Brand.Amber)
                else -> Pill(L.t("$days يوم", "$days d"), Brand.Emerald)
            }
        }
    }
}

// ─────────────────────────── Companies ───────────────────────────

@Composable
private fun CompaniesScreen(vm: PlatformViewModel, padding: PaddingValues, snackbar: SnackbarHostState, open: (String) -> Unit) {
    val companies by vm.companies.collectAsState()
    var query by remember { mutableStateOf("") }
    var create by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val shown = companies.filter { query.isBlank() || it.name.contains(query, true) || it.id.contains(query, true) }
    Box(Modifier.fillMaxSize().padding(padding)) {
        LazyColumn(contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                    leadingIcon = { Icon(Icons.Filled.Search, null) }, placeholder = { Text(L.t("بحث", "Search")) })
            }
            if (shown.isEmpty()) item { EmptyState(L.t("لا توجد شركات بعد — أضف أول عميل", "No companies yet — add your first client"), Icons.Outlined.Apartment) }
            items(shown, key = { it.id }) { c -> CompanyRow(c) { open(c.id) } }
            item { Spacer(Modifier.height(80.dp)) }
        }
        ExtendedFloatingActionButton(
            onClick = { create = true }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text(L.t("شركة جديدة", "New company")) },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }
    if (create) CreateCompanyDialog({ create = false }) { scope.launch { snackbar.showSnackbar(it) } }
}

@Composable
private fun PlanPicker(selected: String, onSelect: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Plans.all.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { p ->
                    FilterChip(selected == p.key, { onSelect(p.key) }, {
                        Text("${p.key} • ${p.maxEmployees} • $${p.monthlyPrice.toInt()}")
                    })
                }
            }
        }
    }
}

@Composable
private fun CreateCompanyDialog(onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var plan by remember { mutableStateOf("trial") }
    var months by remember { mutableStateOf("1") }
    var tz by remember { mutableStateOf("3") }
    var mName by remember { mutableStateOf("") }
    var mUser by remember { mutableStateOf("") }
    var mPass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val action = remember { Action({ error = it }, { busy = it }) }
    val validUser = Regex("^[a-z0-9._@-]{3,60}$").matches(mUser.trim().lowercase())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L.t("شركة جديدة", "New company")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(name, { name = it }, L.t("اسم الشركة *", "Company name *"))
                Field(phone, { phone = it }, L.t("هاتف", "Phone"), keyboard = KeyboardType.Phone)
                Text(L.t("الباقة (الاسم • الموظفون • السعر الشهري)", "Plan (name • staff • monthly price)"))
                PlanPicker(plan) { plan = it }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Field(months, { months = it.filter(Char::isDigit) }, L.t("عدد الأشهر", "Months"), Modifier.weight(1f), keyboard = KeyboardType.Number)
                    Field(tz, { tz = it }, L.t("فرق التوقيت UTC", "UTC offset h"), Modifier.weight(1f), keyboard = KeyboardType.Decimal)
                }
                SectionTitle(L.t("حساب مدير الشركة", "Company manager account"))
                Field(mName, { mName = it }, L.t("اسم المدير *", "Manager name *"))
                Field(mUser, { mUser = it.lowercase().trim() }, L.t("اسم المستخدم أو البريد *", "Username or e-mail *"))
                PasswordField(mPass, { mPass = it }, L.t("كلمة المرور * (6+)", "Password * (6+)"))
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(enabled = !busy && name.isNotBlank() && mName.isNotBlank() && validUser && mPass.length >= 6, onClick = {
                scope.launch {
                    val ok = action.run {
                        Repo.createCompany(
                            name.trim(), phone.trim(), plan, (months.toLongOrNull() ?: 1).coerceAtLeast(1),
                            ((tz.toDoubleOrNull() ?: 3.0) * 60).toLong(), mName.trim(), mUser.trim(), mPass,
                        )
                    }
                    if (ok) { onDone(L.t("تم إنشاء $name — دخول المدير: $mUser", "$name created — manager login: $mUser")); onDismiss() }
                }
            }) { Text(L.t("إنشاء", "Create")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("إلغاء", "Cancel")) } },
    )
}

@Composable
private fun CompanyDetail(vm: PlatformViewModel, c: Company, onBack: () -> Unit) {
    val managers by vm.managers.collectAsState()
    val payments by vm.payments.collectAsState()
    val mine = managers.filter { it.companyId == c.id }
    var renew by remember { mutableStateOf(false) }
    var addManager by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    SubScreen(c.name, onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            AppCard {
                KeyValue(L.t("رمز الشركة", "Company ID"), c.id)
                KeyValue(L.t("الحالة", "Status"), if (c.status == CompanyStatus.ACTIVE) L.t("فعالة", "Active") else L.t("موقوفة", "Suspended"))
                KeyValue(L.t("الباقة", "Plan"), c.plan)
                KeyValue(L.t("الموظفون", "Staff"), "${c.employeeCount} / ${c.maxEmployees}")
                KeyValue(L.t("ينتهي في", "Expires"), c.expiresAt?.let { TimeUtils.fmtDate(TimeUtils.toLocal(it, c.tzOffsetMin).toLocalDate()) } ?: "—")
                KeyValue(L.t("الأيام المتبقية", "Days left"), TimeUtils.daysUntil(c.expiresAt).coerceAtLeast(0).toString())
                KeyValue(L.t("الهاتف", "Phone"), c.contactPhone.ifBlank { "—" })
                msg?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            }
            Button(onClick = { renew = true }, modifier = Modifier.fillMaxWidth()) { Text(L.t("تجديد / ترقية + تسجيل دفعة", "Renew / upgrade + record payment")) }
            OutlinedButton(onClick = { confirm = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.Block, null)
                Text(if (c.status == CompanyStatus.ACTIVE) L.t(" إيقاف الشركة", " Suspend company") else L.t(" إعادة تفعيل الشركة", " Reactivate company"))
            }
            SectionTitle(L.t("المدراء", "Managers"))
            mine.forEach { m ->
                AppCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(m.name, fontWeight = FontWeight.Bold); Text(m.username, style = MaterialTheme.typography.bodySmall) }
                        TextButton(onClick = {
                            scope.launch { msg = runCatching { Repo.setMemberActive(m.uid, !m.active) }.fold({ L.t("تم", "Done") }, { it.userMessage() }) }
                        }) { Text(if (m.active) L.t("إيقاف", "Disable") else L.t("تفعيل", "Enable")) }
                    }
                }
            }
            OutlinedButton(onClick = { addManager = true }, modifier = Modifier.fillMaxWidth()) { Text(L.t("+ إضافة مدير", "+ Add manager")) }
            SectionTitle(L.t("سجل المدفوعات", "Payment history"))
            val ps = payments.filter { it.companyId == c.id }
            if (ps.isEmpty()) Text(L.t("لا توجد مدفوعات", "No payments"), color = MaterialTheme.colorScheme.onSurfaceVariant)
            ps.forEach { p -> PaymentRow(p) }
        }
    }
    if (renew) RenewDialog(c, { renew = false }) { msg = it }
    if (addManager) AddManagerDialog(c, { addManager = false }) { msg = it }
    if (confirm) ConfirmDialog(
        if (c.status == CompanyStatus.ACTIVE) L.t("إيقاف ${c.name}", "Suspend ${c.name}") else L.t("تفعيل ${c.name}", "Reactivate ${c.name}"),
        if (c.status == CompanyStatus.ACTIVE) L.t("سيتوقف تسجيل الحضور لكل موظفي الشركة فورًا.", "All attendance for this company stops immediately.") else L.t("ستعود الشركة للعمل.", "The company resumes."),
        danger = c.status == CompanyStatus.ACTIVE,
        onConfirm = {
            scope.launch {
                msg = runCatching {
                    Repo.setCompanyStatus(c.id, if (c.status == CompanyStatus.ACTIVE) CompanyStatus.SUSPENDED else CompanyStatus.ACTIVE)
                }.fold({ L.t("تم", "Done") }, { it.userMessage() })
            }
        },
        onDismiss = { confirm = false },
    )
}

@Composable
private fun RenewDialog(c: Company, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var plan by remember { mutableStateOf(c.plan) }
    var months by remember { mutableStateOf("1") }
    val suggested = Plans.byKey(plan).monthlyPrice * (months.toLongOrNull() ?: 1)
    var amount by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf("USD") }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val action = remember { Action({ error = it }, { busy = it }) }
    LaunchedEffect(plan, months) { amount = "%.2f".format(java.util.Locale.US, suggested) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L.t("تجديد ${c.name}", "Renew ${c.name}")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PlanPicker(plan) { plan = it }
                Field(months, { months = it.filter(Char::isDigit) }, L.t("عدد الأشهر", "Months"), keyboard = KeyboardType.Number)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Field(amount, { amount = it }, L.t("المبلغ المستلم", "Amount received"), Modifier.weight(2f), keyboard = KeyboardType.Decimal)
                    Field(currency, { currency = it.uppercase().take(3) }, L.t("العملة", "Currency"), Modifier.weight(1f))
                }
                Field(note, { note = it }, L.t("ملاحظة (طريقة الدفع…)", "Note (payment method…)"))
                Text(L.t("التمديد يبدأ من تاريخ الانتهاء الحالي إن لم ينتهِ بعد.", "Extension starts from the current expiry if not yet expired."), style = MaterialTheme.typography.bodySmall)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(enabled = !busy && (months.toLongOrNull() ?: 0) > 0, onClick = {
                scope.launch {
                    if (action.run { Repo.renewCompany(c, plan, months.toLong(), amount.toDoubleOrNull() ?: 0.0, currency, note.trim()) }) {
                        onDone(L.t("تم التجديد", "Renewed")); onDismiss()
                    }
                }
            }) { Text(L.t("تجديد", "Renew")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("إلغاء", "Cancel")) } },
    )
}

@Composable
private fun AddManagerDialog(c: Company, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val action = remember { Action({ error = it }, { busy = it }) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L.t("مدير جديد لـ ${c.name}", "New manager for ${c.name}")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(name, { name = it }, L.t("الاسم", "Name"))
                Field(user, { user = it.lowercase().trim() }, L.t("اسم المستخدم أو البريد", "Username or e-mail"))
                PasswordField(pass, { pass = it }, L.t("كلمة المرور", "Password"))
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(enabled = !busy && name.isNotBlank() && user.length >= 3 && pass.length >= 6, onClick = {
                scope.launch { if (action.run { Repo.addManager(c.id, name.trim(), user, pass) }) { onDone(L.t("تمت الإضافة — الدخول: $user", "Added — login: $user")); onDismiss() } }
            }) { Text(L.t("إضافة", "Add")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("إلغاء", "Cancel")) } },
    )
}

// ─────────────────────────── Payments ───────────────────────────

@Composable
private fun PaymentRow(p: Payment) {
    AppCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(p.companyName, fontWeight = FontWeight.Bold)
                Text(
                    "${p.plan} • ${p.months} ${L.t("شهر", "mo")}" + (p.createdAt?.let { " • " + TimeUtils.fmtDate(TimeUtils.toLocal(it, 180).toLocalDate()) } ?: "") +
                        (if (p.note.isNotBlank()) " • ${p.note}" else ""),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text("%.2f %s".format(p.amount, p.currency), fontWeight = FontWeight.Bold, color = Brand.Emerald)
        }
    }
}

@Composable
private fun PaymentsScreen(activity: FragmentActivity, vm: PlatformViewModel, padding: PaddingValues) {
    val payments by vm.payments.collectAsState()
    LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            val byCurrency = payments.groupBy { it.currency }.mapValues { e -> e.value.sumOf { it.amount } }
            AppCard {
                Text(L.t("إجمالي الإيرادات", "Total revenue"), fontWeight = FontWeight.Bold)
                if (byCurrency.isEmpty()) Text("0")
                byCurrency.forEach { (cur, sum) -> KeyValue(cur, "%.2f".format(sum)) }
            }
        }
        item {
            OutlinedButton(onClick = {
                val rows = mutableListOf(listOf("date", "company", "plan", "months", "amount", "currency", "note"))
                payments.forEach { p ->
                    rows += listOf(
                        p.createdAt?.toDate()?.let { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(it) } ?: "",
                        p.companyName, p.plan, p.months.toString(), "%.2f".format(java.util.Locale.US, p.amount), p.currency, p.note,
                    )
                }
                Share.csv(activity, "hudhur_payments.csv", rows)
            }, modifier = Modifier.fillMaxWidth()) { Text(L.t("تصدير Excel (CSV)", "Export Excel (CSV)")) }
        }
        if (payments.isEmpty()) item { EmptyState(L.t("لا توجد مدفوعات", "No payments yet"), Icons.Outlined.WarningAmber) }
        items(payments, key = { it.id }) { PaymentRow(it) }
    }
}
