package com.hudhur.manager

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.outlined.Business
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.hudhur.core.data.Repo
import com.hudhur.core.data.userMessage
import com.hudhur.core.model.Branch
import com.hudhur.core.model.Company
import com.hudhur.core.model.Shift
import com.hudhur.core.ui.L
import com.hudhur.core.ui.components.Action
import com.hudhur.core.ui.components.AnnouncementsList
import com.hudhur.core.ui.components.AppCard
import com.hudhur.core.ui.components.ConfirmDialog
import com.hudhur.core.ui.components.EmptyState
import com.hudhur.core.ui.components.Field
import com.hudhur.core.ui.components.KeyValue
import com.hudhur.core.ui.components.Pill
import com.hudhur.core.ui.components.ScreenPadding
import com.hudhur.core.ui.components.SubScreen
import com.hudhur.core.ui.theme.Brand
import com.hudhur.core.util.LocationHelper
import kotlinx.coroutines.launch

@Composable
fun MoreScreen(vm: ManagerViewModel, co: Company, padding: PaddingValues, open: (Sub) -> Unit) {
    val branches by vm.branches.collectAsState()
    Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SubscriptionCard(co)
        MenuRow(Icons.Outlined.LocationOn, L.t("الفروع ونطاق الموقع والدوام", "Branches, geofence & shifts"), "${branches.size}") { open(Sub.Branches) }
        MenuRow(Icons.Outlined.Campaign, L.t("الإعلانات للموظفين", "Announcements"), null) { open(Sub.Announcements) }
        MenuRow(Icons.Outlined.Business, L.t("بيانات الشركة", "Company profile"), null) { open(Sub.CompanySettings) }
        MenuRow(Icons.AutoMirrored.Outlined.Logout, L.t("تسجيل الخروج", "Sign out"), null) { vm.signOut() }
    }
}

@Composable
private fun MenuRow(icon: ImageVector, title: String, trailing: String?, onClick: () -> Unit) {
    AppCard(onClick = onClick) {
        ListItem(
            headlineContent = { Text(title, fontWeight = FontWeight.SemiBold) },
            leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
            trailingContent = trailing?.let { { Text(it) } },
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        )
    }
}

// ─────────────────────────── Branches ───────────────────────────

@Composable
fun BranchesScreen(activity: FragmentActivity, vm: ManagerViewModel, co: Company, onBack: () -> Unit) {
    val branches by vm.branches.collectAsState()
    val employees by vm.employees.collectAsState()
    var editing by remember { mutableStateOf<Branch?>(null) }
    var deleting by remember { mutableStateOf<Branch?>(null) }
    val scope = rememberCoroutineScope()

    SubScreen(L.t("الفروع", "Branches"), onBack) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (branches.isEmpty()) item { EmptyState(L.t("أضف أول فرع: قف في موقع العمل واضغط (استخدم موقعي الحالي)", "Add your first branch: stand at the workplace and tap “Use my location”"), Icons.Outlined.LocationOn) }
                items(branches, key = { it.id }) { b ->
                    AppCard(onClick = { editing = b }) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(b.name, fontWeight = FontWeight.Bold)
                            Pill(L.t("${employees.count { it.branchId == b.id }} موظف", "${employees.count { it.branchId == b.id }} staff"), Brand.Indigo)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(L.t("الدوام ${b.shift.start} - ${b.shift.end} • سماح ${b.shift.graceMin} د", "Shift ${b.shift.start} - ${b.shift.end} • grace ${b.shift.graceMin}m"))
                        Text(L.t("النطاق ${b.radiusM.toInt()} م • ", "Radius ${b.radiusM.toInt()} m • ") + "%.5f, %.5f".format(b.lat, b.lng), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = { deleting = b }) { Text(L.t("حذف", "Delete"), color = MaterialTheme.colorScheme.error) }
                    }
                }
                item { Spacer(Modifier.height(80.dp)) }
            }
            ExtendedFloatingActionButton(
                onClick = { editing = Branch() }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text(L.t("فرع جديد", "New branch")) },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            )
        }
    }
    editing?.let { BranchDialog(activity, co, it) { editing = null } }
    deleting?.let { b ->
        ConfirmDialog(
            L.t("حذف ${b.name}", "Delete ${b.name}"),
            L.t("انقل موظفي هذا الفرع لفرع آخر أولًا، وإلا لن يتمكنوا من التسجيل.", "Move this branch's staff first, otherwise they cannot check in."),
            danger = true, onConfirm = { scope.launch { runCatching { Repo.deleteBranch(co.id, b.id) } } }, onDismiss = { deleting = null },
        )
    }
}

@Composable
private fun BranchDialog(activity: FragmentActivity, co: Company, b: Branch, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(b.name) }
    var lat by remember { mutableStateOf(if (b.id.isBlank()) "" else b.lat.toString()) }
    var lng by remember { mutableStateOf(if (b.id.isBlank()) "" else b.lng.toString()) }
    var radius by remember { mutableStateOf(b.radiusM.toFloat()) }
    var start by remember { mutableStateOf(b.shift.start) }
    var end by remember { mutableStateOf(b.shift.end) }
    var grace by remember { mutableStateOf(b.shift.graceMin.toString()) }
    var weekend by remember { mutableStateOf(b.shift.weekendDays.toSet()) }
    var busy by remember { mutableStateOf(false) }
    var locating by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val action = remember { Action({ error = it }, { busy = it }) }

    val useMyLocation: () -> Unit = {
        scope.launch {
            locating = true
            val f = LocationHelper.currentFix(activity)
            locating = false
            if (f == null) error = L.t("تعذر تحديد الموقع", "Could not get location")
            else { lat = "%.6f".format(java.util.Locale.US, f.lat); lng = "%.6f".format(java.util.Locale.US, f.lng); error = null }
        }
    }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { if (it.values.any { g -> g }) useMyLocation() }
    val validTime = { s: String -> Regex("^([01]\\d|2[0-3]):[0-5]\\d$").matches(s) }
    val dayNames = listOf(
        1L to L.t("الإثنين", "Mon"), 2L to L.t("الثلاثاء", "Tue"), 3L to L.t("الأربعاء", "Wed"), 4L to L.t("الخميس", "Thu"),
        5L to L.t("الجمعة", "Fri"), 6L to L.t("السبت", "Sat"), 7L to L.t("الأحد", "Sun"),
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (b.id.isBlank()) L.t("فرع جديد", "New branch") else L.t("تعديل الفرع", "Edit branch")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(name, { name = it }, L.t("اسم الفرع *", "Branch name *"))
                OutlinedButton(onClick = { if (LocationHelper.hasPermission(activity)) useMyLocation() else perm.launch(LocationHelper.permissions) }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.MyLocation, null); Spacer(Modifier.width(6.dp))
                    Text(if (locating) L.t("جاري التحديد…", "Locating…") else L.t("استخدم موقعي الحالي", "Use my current location"))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Field(lat, { lat = it }, "Lat", Modifier.weight(1f), keyboard = KeyboardType.Decimal)
                    Field(lng, { lng = it }, "Lng", Modifier.weight(1f), keyboard = KeyboardType.Decimal)
                }
                Text(L.t("نطاق التسجيل: ${radius.toInt()} متر", "Check-in radius: ${radius.toInt()} m"))
                Slider(radius, { radius = it }, valueRange = 30f..1000f, steps = 0)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Field(start, { start = it }, L.t("بداية الدوام", "Start"), Modifier.weight(1f))
                    Field(end, { end = it }, L.t("نهاية الدوام", "End"), Modifier.weight(1f))
                }
                Field(grace, { grace = it.filter(Char::isDigit) }, L.t("دقائق السماح قبل احتساب التأخير", "Grace minutes before late"), keyboard = KeyboardType.Number)
                Text(L.t("أيام العطلة الأسبوعية", "Weekly days off"))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    dayNames.chunked(4).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            row.forEach { (d, n) -> FilterChip(d in weekend, { weekend = if (d in weekend) weekend - d else weekend + d }, { Text(n) }) }
                        }
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            val la = lat.toDoubleOrNull(); val lo = lng.toDoubleOrNull()
            Button(enabled = !busy && name.isNotBlank() && la != null && lo != null && validTime(start) && validTime(end), onClick = {
                scope.launch {
                    val ok = action.run {
                        Repo.saveBranch(
                            co.id,
                            b.copy(
                                name = name.trim(), lat = la!!, lng = lo!!, radiusM = radius.toDouble().coerceIn(20.0, 5000.0),
                                shift = Shift(start, end, grace.toLongOrNull() ?: 0, weekend.sorted()),
                            ),
                        )
                    }
                    if (ok) onDismiss()
                }
            }) { Text(L.t("حفظ", "Save")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("إلغاء", "Cancel")) } },
    )
}

// ─────────────────────────── Announcements ───────────────────────────

@Composable
fun AnnouncementsScreen(vm: ManagerViewModel, co: Company, me: MAuth.Ready, onBack: () -> Unit) {
    val items by vm.announcements.collectAsState()
    var compose by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    SubScreen(L.t("الإعلانات", "Announcements"), onBack, actions = {
        TextButton(onClick = { compose = true }) { Text(L.t("+ إعلان", "+ New")) }
    }) { padding ->
        AnnouncementsList(items, co.tzOffsetMin, padding) { a -> scope.launch { runCatching { Repo.deleteAnnouncement(co.id, a.id) } } }
    }
    if (compose) {
        var title by remember { mutableStateOf("") }
        var body by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        val action = remember { Action({ error = it }, { busy = it }) }
        AlertDialog(
            onDismissRequest = { compose = false },
            title = { Text(L.t("إعلان جديد لكل الموظفين", "New announcement to all staff")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field(title, { title = it }, L.t("العنوان", "Title"))
                    Field(body, { body = it }, L.t("النص", "Message"), singleLine = false, minLines = 4)
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                Button(enabled = !busy && title.isNotBlank() && body.isNotBlank(), onClick = {
                    scope.launch { if (action.run { Repo.postAnnouncement(co.id, title.trim(), body.trim(), me.name) }) compose = false }
                }) { Text(L.t("نشر", "Publish")) }
            },
            dismissButton = { TextButton(onClick = { compose = false }) { Text(L.t("إلغاء", "Cancel")) } },
        )
    }
}

// ─────────────────────────── Company profile ───────────────────────────

@Composable
fun CompanyScreen(vm: ManagerViewModel, co: Company, onBack: () -> Unit) {
    var name by remember { mutableStateOf(co.name) }
    var phone by remember { mutableStateOf(co.contactPhone) }
    var tzHours by remember { mutableStateOf((co.tzOffsetMin / 60.0).toString()) }
    var msg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    SubScreen(L.t("بيانات الشركة", "Company profile"), onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Field(name, { name = it }, L.t("اسم الشركة", "Company name"))
            Field(phone, { phone = it }, L.t("هاتف التواصل", "Contact phone"), keyboard = KeyboardType.Phone)
            Field(tzHours, { tzHours = it }, L.t("فرق التوقيت عن UTC بالساعات (السعودية 3، مصر 2 أو 3، الإمارات 4)", "UTC offset in hours (e.g. 3 for Riyadh)"), keyboard = KeyboardType.Decimal)
            Button(onClick = {
                scope.launch {
                    val tz = ((tzHours.toDoubleOrNull() ?: 3.0) * 60).toLong()
                    msg = runCatching { Repo.updateCompanyProfile(co.id, name.trim(), phone.trim(), tz) }
                        .fold({ L.t("تم الحفظ", "Saved") }, { it.userMessage() })
                }
            }, modifier = Modifier.fillMaxWidth()) { Text(L.t("حفظ", "Save")) }
            msg?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            AppCard {
                KeyValue(L.t("رمز الشركة", "Company ID"), co.id)
                KeyValue(L.t("الباقة", "Plan"), co.plan)
                KeyValue(L.t("الحد الأقصى للموظفين", "Max employees"), co.maxEmployees.toString())
            }
            Text(
                L.t("لتجديد الاشتراك أو ترقية الباقة تواصل مع مزود الخدمة.", "To renew or upgrade, contact your service provider."),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
