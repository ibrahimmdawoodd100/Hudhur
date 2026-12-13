package com.hudhur.manager

import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import com.hudhur.core.backup.Backup
import com.hudhur.core.data.Accounts
import com.hudhur.core.data.AppError
import com.hudhur.core.data.Fb
import com.hudhur.core.data.Store
import com.hudhur.core.data.asNode
import com.hudhur.core.data.b
import com.hudhur.core.data.children
import com.hudhur.core.data.s
import com.hudhur.core.data.read
import com.hudhur.core.logic.T
import com.hudhur.core.ui.BasmaTheme
import com.hudhur.core.ui.BlockedScreen
import com.hudhur.core.ui.C
import com.hudhur.core.ui.CenterScreen
import com.hudhur.core.ui.Confirm
import com.hudhur.core.ui.ConnectionSetupScreen
import com.hudhur.core.ui.DirLoginScreen
import com.hudhur.core.ui.GhostBtn
import com.hudhur.core.ui.IconTxt
import com.hudhur.core.ui.Logo
import com.hudhur.core.ui.PinPad
import com.hudhur.core.ui.Spinner
import com.hudhur.core.ui.TopBar
import com.hudhur.core.ui.liveValue
import com.hudhur.core.ui.rememberScope
import com.hudhur.core.ui.task
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

sealed interface MScr {
    data object Setup : MScr
    data object Splash : MScr
    data object Login : MScr
    data class Pin(val m: MgrModel) : MScr
    data class Main(val m: MgrModel) : MScr
    data class Blocked(val icon: String, val title: String, val msg: String) : MScr
}

class MainActivity : FragmentActivity() {
    var lastTouch by mutableLongStateOf(System.currentTimeMillis())
    var onLocPerm: (() -> Unit)? = null
    private val perms = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onLocPerm?.invoke(); onLocPerm = null }
    fun askLocation(then: () -> Unit) {
        onLocPerm = then
        perms.launch(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    override fun onUserInteraction() { super.onUserInteraction(); lastTouch = System.currentTimeMillis() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33) registerForActivityResult(ActivityResultContracts.RequestPermission()) {}.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        setContent { BasmaTheme { ManagerRoot(this) } }
    }
}

const val LOCK_MS = 1_800_000L

@Composable
fun ManagerRoot(act: MainActivity) {
    val ctx = act.applicationContext
    val store = remember { Store(ctx) }
    var scr by remember { mutableStateOf<MScr>(if (Fb.directoryConfig(ctx) == null) MScr.Setup else MScr.Splash) }

    fun logout() {
        // resetFirebaseConfig(): forget this company on this phone
        runCatching { store.tenantConfig?.let { Fb.auth(Fb.app(ctx, it)).signOut() } }
        runCatching { Fb.auth(Accounts.directoryApp(ctx)).signOut() }
        store.tenantConfig = null; store.companyId = null; store["manager_dir_uid"] = null
        scr = MScr.Login
    }

    suspend fun open(m: MgrModel): MScr {
        runCatching { T.serverOffsetMs = (m.db.getReference(".info/serverTimeOffset").read(5000).value as? Number)?.toLong() ?: 0L }
        m.loadInfo()
        m.blocked()?.let { return MScr.Blocked(it.first, it.second, it.third) }
        val sess = m.store.long("admin_session_${m.cid}")
        return if (sess > 0 && System.currentTimeMillis() - sess < LOCK_MS) MScr.Main(m) else MScr.Pin(m)
    }

    when (val s = scr) {
        MScr.Setup -> ConnectionSetupScreen { scr = MScr.Splash }
        MScr.Splash -> {
            LaunchedEffect(Unit) {
                scr = runCatching {
                    val cfg = store.tenantConfig ?: return@runCatching MScr.Login
                    val cid = store.companyId ?: return@runCatching MScr.Login
                    val app = Fb.app(ctx, cfg)
                    if (Fb.auth(app).currentUser == null) return@runCatching MScr.Login
                    open(MgrModel(ctx, app, cid, store["manager_dir_uid"].orEmpty()))
                }.getOrElse { com.hudhur.core.ui.Ui.err("خطأ في الاتصال — تحقق من الإنترنت وأعد التحميل"); MScr.Login }
            }
            CenterScreen { Logo("🏢"); Spacer(Modifier.height(16.dp)); Text("بصمة المدير", fontSize = 22.sp, fontWeight = FontWeight.Black); Spinner() }
        }
        MScr.Login -> DirLoginScreen("🏢", "دخول المدير", "أدخل اسم المستخدم والرقم السري الذي أعطاك إياه المورّد", onLogin = { u, p ->
            val rec = Accounts.directoryLogin(ctx, u, p, "managers")
            val cfg = rec.tenantConfig ?: Fb.directoryConfig(ctx)!!
            val (app, member) = Accounts.tenantLogin(ctx, cfg, rec.companyId, Fb.email(u), p)
            if (member.s("role") != "manager" && member.s("role") != "seller") throw AppError("هذا الحساب ليس حساب مدير لهذه الشركة — تواصل مع المورّد")
            store.tenantConfig = cfg; store.companyId = rec.companyId; store["manager_dir_uid"] = rec.uid
            scr = open(MgrModel(ctx, app, rec.companyId, rec.uid))
        }) { if (!Fb.directoryBuiltIn()) GhostBtn("⚙️ تغيير إعدادات الاتصال") { Fb.clearDirectoryConfig(ctx); scr = MScr.Setup } }
        is MScr.Pin -> PinScreen(s.m, onOk = {
            s.m.store.putLong("admin_session_${s.m.cid}", System.currentTimeMillis()); act.lastTouch = System.currentTimeMillis(); scr = MScr.Main(s.m)
        }, onReset = { logout() })
        is MScr.Main -> {
            LaunchedEffect(s.m) {
                // lock after 30 minutes without activity; re-check the subscription every 5 minutes
                var lastSub = System.currentTimeMillis()
                while (true) {
                    delay(15_000)
                    if (System.currentTimeMillis() - act.lastTouch > LOCK_MS) { s.m.store.putLong("admin_session_${s.m.cid}", 0); scr = MScr.Pin(s.m); break }
                    s.m.store.putLong("admin_session_${s.m.cid}", act.lastTouch)
                    if (System.currentTimeMillis() - lastSub > 300_000) {
                        lastSub = System.currentTimeMillis()
                        runCatching { s.m.loadInfo() }
                        val b = s.m.blocked()
                        if (b != null) { scr = MScr.Blocked(b.first, b.second, b.third); break }
                    }
                }
            }
            ManagerMain(act, s.m, onLock = { s.m.store.putLong("admin_session_${s.m.cid}", 0); scr = MScr.Pin(s.m) }, onLogout = { logout() })
        }
        is MScr.Blocked -> BlockedScreen(s.icon, s.title, s.msg) { logout() }
    }
}

@Composable
fun PinScreen(m: MgrModel, onOk: () -> Unit, onReset: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    var stored by remember { mutableStateOf<String?>(null) }
    var showReset by remember { mutableStateOf(false) }
    var askReset by remember { mutableStateOf(false) }
    val scope = rememberScope()
    LaunchedEffect(Unit) { stored = runCatching { m.adminPin() }.getOrElse { "" } }
    CenterScreen {
        Logo(m.info.s("logo"))
        Spacer(Modifier.height(12.dp))
        Text(m.companyName + " (${m.cid})", fontSize = 18.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
        Text("🔐 أدخل رمز الدخول", color = C.Text2)
        Spacer(Modifier.height(16.dp))
        PinPad(pin, err, onKey = { k ->
            err = null; pin += k
            if (pin.length >= 4) scope.launch {
                delay(150)
                val sp = stored
                when {
                    sp == null -> { err = "جاري تحميل البيانات..."; pin = "" }
                    sp.isEmpty() -> { err = "⚠️ لم يتم إيجاد بيانات الشركة — تحقق من الحساب أو اضغط إعادة ضبط"; showReset = true; pin = "" }
                    pin == sp -> onOk()
                    pin.length >= maxOf(sp.length, 4) -> { err = "❌ رمز غير صحيح، حاول مجدداً"; pin = "" }
                }
            }
        }, onDel = { pin = pin.dropLast(1); err = null })
        Spacer(Modifier.height(10.dp))
        GhostBtn(if (showReset) "⚠️ إعادة ضبط" else "🚪 تسجيل الخروج من هذا الجهاز", color = if (showReset) C.Red else C.Text2) { askReset = true }
    }
    if (askReset) Confirm("تسجيل الخروج", "سيتم تسجيل الخروج من هذا الجهاز وحذف بيانات الشركة المحفوظة محليًا. هل أنت متأكد؟", "تأكيد", onReset) { askReset = false }
}

val PAGES = listOf(
    "dash" to "📊 لوحة التحكم", "attend" to "📋 سجلات الحضور", "emps" to "👥 الموظفون", "approvals" to "✅ طلبات التسجيل",
    "excuses" to "📝 الأعذار", "leaves" to "🌴 الإجازات والمهام", "locs" to "📍 مراجعة المواقع", "messages" to "💬 الرسائل الخاصة",
    "warehouses" to "🏭 إدارة الفروع", "settings" to "⚙️ الإعدادات", "reports" to "📄 تقارير PDF", "payroll" to "💰 الرواتب",
    "admin-notifs" to "🔔 إشعارات النشاط", "backup" to "🛡 النسخ الاحتياطي",
)

@Composable
fun ManagerMain(act: MainActivity, m: MgrModel, onLock: () -> Unit, onLogout: () -> Unit) {
    var page by remember { mutableStateOf("dash") }
    var reload by remember { mutableIntStateOf(0) }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberScope()
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        m.keepAllSynced()
        scope.task("جاري تحميل البيانات...", onError = { com.hudhur.core.ui.Ui.err("خطأ في تحميل البيانات") }) { m.loadAll(); loaded = true }
        Backup.schedule(m.ctx, ManagerBackupWorker::class.java, "manager_${m.cid}")
    }
    // badges (loadBadges / loadAdminNotifBadge)
    val pendLeaves = liveValue("bl") { m.ref("leaves").orderByChild("status").equalTo("pending") }.asNode().size
    val pendLoc = liveValue("bloc") { m.ref("records").orderByChild("locStatus").equalTo("pending") }.asNode().size
    val pendExc = liveValue("be") { m.ref("excuses").orderByChild("status").equalTo("pending") }.asNode().size
    val missions = liveValue("bm") { m.ref("missions") }.asNode().children().count { it.second.s("status") == "assigned" || it.second.s("status") == "started" }
    val pendReg = m.employees.count { it.value.s("status") == "pending" }
    val adminNotifs = liveValue("an") { m.ref("notifications/admin") }
    val unread = adminNotifs.asNode().children().count { it.second.b("read") != true }
    var soundOn by remember { mutableStateOf(m.store["admin_sound"] != "false") }
    var lastCount by remember { mutableIntStateOf(-1) }
    LaunchedEffect(unread) {
        if (adminNotifs != null) {
            if (lastCount >= 0 && unread > lastCount && soundOn) playNotifSound()
            lastCount = unread
        }
    }
    val badges = mapOf("leaves" to pendLeaves + missions, "locs" to pendLoc, "excuses" to pendExc, "approvals" to pendReg, "admin-notifs" to unread)

    ModalNavigationDrawer(drawerState = drawer, drawerContent = {
        ModalDrawerSheet(drawerContainerColor = C.Surface) {
            Column(Modifier.statusBarsPadding().verticalScroll(rememberScrollState()).padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(m.info.s("logo").ifBlank { "🏭" }, fontSize = 30.sp); Spacer(Modifier.width(8.dp))
                    Text(m.companyName, fontWeight = FontWeight.Black, fontSize = 17.sp)
                }
                Spacer(Modifier.height(12.dp))
                PAGES.forEach { (k, v) ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (page == k) C.Gold.copy(.15f) else C.Surface)
                        .clickable { page = k; reload++; scope.launch { drawer.close() } }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(v, Modifier.weight(1f), color = if (page == k) C.Gold else C.Text, fontWeight = FontWeight.SemiBold)
                        val b = badges[k] ?: 0
                        if (b > 0) Text("$b", Modifier.clip(RoundedCornerShape(10.dp)).background(C.Red).padding(horizontal = 7.dp, vertical = 1.dp), color = androidx.compose.ui.graphics.Color.White, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(12.dp))
                GhostBtn("🔒 قفل") { onLock() }
                GhostBtn("🚪 تسجيل الخروج", color = C.Red) { onLogout() }
            }
        }
    }) {
        Column(Modifier.fillMaxSize()) {
            TopBar(PAGES.firstOrNull { it.first == page }?.second?.drop(2)?.trim() ?: "", m.companyName, start = { IconTxt("☰") { scope.launch { drawer.open() } } }) {
                IconTxt(if (soundOn) "🔊" else "🔇") {
                    soundOn = !soundOn; m.store["admin_sound"] = if (soundOn) "true" else "false"
                    com.hudhur.core.ui.Ui.ok(if (soundOn) "تم تشغيل صوت الإشعارات" else "تم إيقاف صوت الإشعارات")
                }
                IconTxt("🔔", unread) { page = "admin-notifs"; reload++ }
                IconTxt("↻") { reload++ }
            }
            Box(Modifier.weight(1f)) {
                if (!loaded) Spinner() else when (page) {
                    "dash" -> DashboardPage(m, reload)
                    "attend" -> AttendancePage(m, reload)
                    "emps" -> EmployeesPage(m, reload)
                    "approvals" -> ApprovalsPage(m, reload)
                    "excuses" -> ExcusesPage(m)
                    "leaves" -> LeavesPage(m, reload)
                    "locs" -> LocReviewPage(m, reload)
                    "messages" -> MessagesPage(m, reload)
                    "warehouses" -> WarehousesPage(act, m, reload)
                    "settings" -> SettingsPage(act, m, reload)
                    "reports" -> ReportsPage(m)
                    "payroll" -> PayrollPage(m)
                    "admin-notifs" -> AdminNotifsPage(m, adminNotifs)
                    "backup" -> BackupPage(act, m)
                }
            }
        }
    }
}

/** The two-tone "ding" of the old playNotifSound(). */
fun playNotifSound() {
    runCatching {
        val tg = android.media.ToneGenerator(android.media.AudioManager.STREAM_NOTIFICATION, 60)
        tg.startTone(android.media.ToneGenerator.TONE_PROP_BEEP2, 300)
    }
}
