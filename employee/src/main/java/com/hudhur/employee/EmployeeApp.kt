package com.hudhur.employee

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.EventNote
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hudhur.core.model.CompanyStatus
import com.hudhur.core.model.RequestStatus
import com.hudhur.core.ui.L
import com.hudhur.core.ui.components.AnnouncementsList
import com.hudhur.core.ui.components.BlockedScreen
import com.hudhur.core.ui.components.Loading
import com.hudhur.core.ui.components.LoginScreen
import com.hudhur.core.ui.components.Tab
import com.hudhur.core.ui.components.TabScaffold
import com.hudhur.core.util.Biometric
import kotlinx.coroutines.launch

@Composable
fun EmployeeApp(activity: FragmentActivity, vm: EmployeeViewModel = viewModel()) {
    val auth by vm.auth.collectAsState()
    when (val a = auth) {
        AuthState.Checking -> Loading()
        AuthState.SignedOut -> LoginScreen(
            appName = L.t("حضور", "Hudhur"),
            tagline = L.t("تسجيل الحضور والانصراف بالبصمة والموقع", "Biometric & location attendance"),
            onLogin = { u, p -> vm.signIn(u, p) },
        )
        is AuthState.Error -> BlockedScreen(L.t("تعذر الاتصال", "Connection problem"), a.message) { vm.signOut() }
        is AuthState.Ready -> {
            val unlocked by vm.unlocked.collectAsState()
            if (!unlocked) LockScreen(activity) { vm.unlocked.value = true } else MainShell(activity, vm)
        }
    }
}

/** App-open lock: fingerprint / face / device PIN before any data is shown. */
@Composable
private fun LockScreen(activity: FragmentActivity, onUnlocked: () -> Unit) {
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    val prompt: () -> Unit = {
        scope.launch {
            if (!Biometric.available(activity)) { onUnlocked(); return@launch }
            val err = Biometric.authenticate(activity, L.t("حضور", "Hudhur"), L.t("تحقق من هويتك للمتابعة", "Verify it's you"))
            if (err == null) onUnlocked() else error = err
        }
    }
    LaunchedEffect(Unit) { prompt() }
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Filled.Fingerprint, null, Modifier.padding(8.dp).height(96.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text(L.t("التطبيق مقفل", "App locked"), fontSize = 22.sp, fontWeight = FontWeight.Bold)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
        Spacer(Modifier.height(20.dp))
        Button(onClick = prompt) { Text(L.t("فتح بالبصمة", "Unlock")) }
    }
}

@Composable
private fun MainShell(activity: FragmentActivity, vm: EmployeeViewModel) {
    val member by vm.member.collectAsState()
    val company by vm.company.collectAsState()
    val announcements by vm.announcements.collectAsState()
    val requests by vm.requests.collectAsState()
    var tab by rememberSaveable { mutableStateOf("home") }
    val snackbar = remember { SnackbarHostState() }

    val co = company
    val m = member
    if (co == null || m == null) { Loading(); return }
    if (!m.active) {
        BlockedScreen(L.t("الحساب موقوف", "Account disabled"), L.t("تواصل مع مديرك", "Contact your manager")) { vm.signOut() }
        return
    }
    if (co.status != CompanyStatus.ACTIVE || co.isExpired) {
        BlockedScreen(
            if (co.status != CompanyStatus.ACTIVE) L.t("اشتراك الشركة موقوف", "Subscription suspended") else L.t("انتهى اشتراك الشركة", "Subscription expired"),
            L.t("لا يمكن تسجيل الحضور حاليًا. يرجى إبلاغ الإدارة.", "Attendance is paused. Please inform your management."),
        ) { vm.signOut() }
        return
    }

    val tabs = listOf(
        Tab("home", L.t("الرئيسية", "Home"), Icons.Outlined.Home),
        Tab("history", L.t("سجلي", "History"), Icons.Outlined.History),
        Tab("requests", L.t("طلباتي", "Requests"), Icons.Outlined.EventNote,
            badge = requests.count { it.status != RequestStatus.PENDING && isRecent(it.decidedAt?.seconds) }),
        Tab("news", L.t("الإعلانات", "News"), Icons.Outlined.Campaign, badge = announcements.count { isRecent(it.createdAt?.seconds) }),
        Tab("profile", L.t("حسابي", "Profile"), Icons.Outlined.Person),
    )
    TabScaffold(
        title = co.name,
        subtitle = m.name,
        tabs = tabs,
        selected = tab,
        onSelect = { tab = it },
        snackbar = snackbar,
        actions = { if (tab == "profile") TextButton(onClick = { vm.signOut() }) { Text(L.t("خروج", "Sign out")) } },
    ) { padding ->
        when (tab) {
            "home" -> HomeScreen(activity, vm, co, m, padding, snackbar)
            "history" -> HistoryScreen(vm, co, padding)
            "requests" -> RequestsScreen(vm, co, m, padding, snackbar)
            "news" -> AnnouncementsList(announcements, co.tzOffsetMin, padding)
            "profile" -> ProfileScreen(activity, vm, co, m, padding, snackbar)
        }
    }
}

/** Within the last 3 days – drives the small red badges. */
private fun isRecent(seconds: Long?): Boolean =
    seconds != null && System.currentTimeMillis() / 1000 - seconds < 3 * 24 * 3600
