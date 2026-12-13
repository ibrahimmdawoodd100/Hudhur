package com.hudhur.employee

import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.ValueEventListener
import com.hudhur.core.data.Accounts
import com.hudhur.core.data.AppError
import com.hudhur.core.data.Fb
import com.hudhur.core.data.Node
import com.hudhur.core.data.Store
import com.hudhur.core.data.asNode
import com.hudhur.core.data.del
import com.hudhur.core.data.list
import com.hudhur.core.data.node
import com.hudhur.core.data.patch
import com.hudhur.core.data.put
import com.hudhur.core.data.read
import com.hudhur.core.data.s
import com.hudhur.core.data.userMessage
import com.hudhur.core.ui.BCard
import com.hudhur.core.ui.BasmaTheme
import com.hudhur.core.ui.BlockedScreen
import com.hudhur.core.ui.Btn
import com.hudhur.core.ui.C
import com.hudhur.core.ui.CenterScreen
import com.hudhur.core.ui.ConnectionSetupScreen
import com.hudhur.core.ui.DirLoginScreen
import com.hudhur.core.ui.GhostBtn
import com.hudhur.core.ui.Hint
import com.hudhur.core.ui.InfoRow
import com.hudhur.core.ui.Logo
import com.hudhur.core.ui.PinPad
import com.hudhur.core.ui.Spinner
import com.hudhur.core.ui.Ui
import com.hudhur.core.ui.rememberScope
import com.hudhur.core.ui.task
import com.hudhur.core.util.BioError
import com.hudhur.core.util.BioKey
import com.hudhur.core.util.Device
import com.hudhur.core.util.LocationHelper
import kotlinx.coroutines.delay

sealed interface Scr {
    data object Setup : Scr
    data object Splash : Scr
    data object Login : Scr
    data class Activate(val m: EmpModel, val emp: Node) : Scr
    data class Warehouses(val m: EmpModel) : Scr
    data class BioLogin(val m: EmpModel) : Scr
    data class Main(val m: EmpModel) : Scr
    data class Blocked(val icon: String, val title: String, val msg: String) : Scr
}

class MainActivity : FragmentActivity() {
    private val askPerms = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onPerms?.invoke() }
    var onPerms: (() -> Unit)? = null

    fun requestPerms() {
        val p = LocationHelper.permissions.toMutableList()
        if (Build.VERSION.SDK_INT >= 33) p += android.Manifest.permission.POST_NOTIFICATIONS
        askPerms.launch(p.toTypedArray())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { BasmaTheme { EmployeeRoot(this) } }
    }
}

@Composable
fun EmployeeRoot(act: MainActivity) {
    val ctx = act.applicationContext
    val store = remember { Store(ctx) }
    var scr by remember { mutableStateOf<Scr>(if (Fb.directoryConfig(ctx) == null) Scr.Setup else Scr.Splash) }
    val scope = rememberScope()

    fun fullLogout() {
        runCatching { store.tenantConfig?.let { Fb.auth(Fb.app(ctx, it)).signOut() } }
        runCatching { Fb.auth(Accounts.directoryApp(ctx)).signOut() }
        store["ap_emp"] = null; store["ap_wh"] = null; store.tenantConfig = null; store.companyId = null; store["emp_id"] = null
        scr = Scr.Login
    }

    /** restoreSession() */
    suspend fun restore(): Scr {
        val cfg = store.tenantConfig ?: return Scr.Login
        val cid = store.companyId ?: return Scr.Login
        val app = Fb.app(ctx, cfg)
        if (Fb.auth(app).currentUser == null) return Scr.Login
        val eid = store["emp_id"] ?: return Scr.Login
        val m = EmpModel(ctx, app, cid, eid)
        m.syncOffset()
        runCatching { m.loadInfo() }
        m.blocked()?.let { return Scr.Blocked(it.first, it.second, it.third) }
        if (store["ap_emp"] != eid) return Scr.Warehouses(m)
        val emp = runCatching { m.ref("employees/$eid").node() }.getOrElse { return Scr.Warehouses(m) }
        if (emp.isEmpty() || emp.s("status") != "approved") { store["ap_emp"] = null; return Scr.Warehouses(m) }
        if (BioKey.credIdOf(m.alias) == null) return Scr.Warehouses(m)
        m.emp = emp
        return Scr.Main(m)
    }

    when (val s = scr) {
        Scr.Setup -> ConnectionSetupScreen { scr = Scr.Splash }
        Scr.Splash -> {
            LaunchedEffect(Unit) { scr = runCatching { restore() }.getOrElse { Scr.Login } }
            CenterScreen { Logo("🫆"); Spacer(Modifier.height(16.dp)); Text("بصمة الموظف", fontSize = 22.sp, fontWeight = FontWeight.Black); Spinner() }
        }
        Scr.Login -> DirLoginScreen("👷", "تسجيل دخول الموظف", "أدخل اسم المستخدم والرقم السري الذي أعطاك إياه المدير", onLogin = { u, p ->
            // directoryEmployeeLogin()
            val rec = Accounts.directoryLogin(ctx, u, p, "employees")
            val cfg = rec.tenantConfig ?: Fb.directoryConfig(ctx)!!
            val (app, member) = Accounts.tenantLogin(ctx, cfg, rec.companyId, Fb.email(u), p)
            val eid = member.s("employeeId").ifBlank { rec.employeeId }
            if (member.s("role") != "employee" || eid.isBlank()) throw AppError("لم يُعثر على بيانات الموظف — تواصل مع مديرك")
            store.tenantConfig = cfg; store.companyId = rec.companyId; store["emp_id"] = eid
            val m = EmpModel(ctx, app, rec.companyId, eid)
            m.syncOffset(); m.loadInfo()
            m.blocked()?.let { scr = Scr.Blocked(it.first, it.second, it.third); return@DirLoginScreen }
            val emp = m.ref("employees/$eid").node()
            if (emp.isEmpty()) throw AppError("لم يُعثر على بيانات الموظف — تواصل مع مديرك")
            store["ap_emp"] = null; store["ap_wh"] = null
            scr = Scr.Activate(m, emp)
        }) { if (!Fb.directoryBuiltIn()) GhostBtn("⚙️ تغيير إعدادات الاتصال") { Fb.clearDirectoryConfig(ctx); scr = Scr.Setup } }
        is Scr.Activate -> ActivateScreen(act, s.m, s.emp, onDone = { scr = Scr.Main(s.m) }, onBack = { fullLogout() })
        is Scr.Warehouses -> WarehousesScreen(s.m, onEnter = { scr = Scr.BioLogin(s.m) }, onNewAccount = { fullLogout() })
        is Scr.BioLogin -> BioLoginScreen(act, s.m, onOk = { scr = Scr.Main(s.m) }, onReplaced = { fullLogout() }, onBack = { scr = Scr.Warehouses(s.m) })
        is Scr.Main -> {
            // re-check the subscription every 5 minutes while the app is open
            LaunchedEffect(s.m) {
                while (true) {
                    delay(300_000)
                    runCatching { s.m.loadInfo() }
                    s.m.blocked()?.let { scr = Scr.Blocked(it.first, it.second, it.third) }
                }
            }
            MainScreen(act, s.m, onLogout = { store["ap_wh"] = null; Ui.toast("تم تسجيل الخروج"); scr = Scr.Warehouses(s.m) }, onReplaced = { fullLogout() })
        }
        is Scr.Blocked -> BlockedScreen(s.icon, s.title, s.msg) { fullLogout() }
    }
}

/** s-activate: bind this phone + fingerprint to the employee (activateBio / requestDeviceBypass). */
@Composable
fun ActivateScreen(act: MainActivity, m: EmpModel, emp: Node, onDone: () -> Unit, onBack: () -> Unit) {
    val scope = rememberScope()
    var status by remember { mutableStateOf("اضغط على البصمة لتفعيل حسابك على هذا الجهاز") }
    var statusColor by remember { mutableStateOf(C.Text2) }
    var busy by remember { mutableStateOf(false) }
    var bypassApproved by remember { mutableStateOf(false) }
    var showBypassBtn by remember { mutableStateOf(false) }
    var bypassMsg by remember { mutableStateOf<String?>(null) }
    var bypassColor by remember { mutableStateOf(C.Gold) }
    var waiting by remember { mutableStateOf(false) }
    val fp = remember { Device.fingerprint(m.ctx) }

    fun activate() {
        if (busy) return
        busy = true; status = "جاري التحقق..."; statusColor = C.Text2
        scope.task(onError = { e ->
            busy = false; statusColor = C.Red
            status = if (e is BioError && e.kind == "Abort") "لم تسمح بالبصمة — اضغط مرة أخرى" else e.userMessage().let { if (e is BioError) it else "فشل تسجيل البصمة: $it" }
        }) {
            if (!BioKey.available(act)) throw AppError(BioKey.statusMessage(act) ?: "الجهاز لا يدعم البصمة")
            if (!bypassApproved) {
                val owner = m.ref("devices/$fp").read().value as? String
                if (owner != null && owner != m.eid) {
                    busy = false; statusColor = C.Red; status = "هذا الجهاز مسجّل بالفعل لموظف آخر"; showBypassBtn = true
                    return@task
                }
            }
            status = "جاري تسجيل البصمة..."
            val cred = BioKey.create(m.alias)
            BioKey.verify(act, m.alias, "تفعيل البصمة", "ضع إصبعك لتسجيل بصمتك على هذا الجهاز")
            val cur = m.ref("employees/${m.eid}").node()
            val up = mutableMapOf<String, Any?>(
                "devices/$fp" to m.eid,
                "employees/${m.eid}/credId" to cred,
                "employees/${m.eid}/deviceFingerprint" to fp,
            )
            if (cur.s("status") == "pending_activation") up["employees/${m.eid}/status"] = "approved"
            m.db.getReference("companies/${m.cid}").patch(up)
            if (bypassApproved) runCatching { m.ref("deviceBypassRequests/${m.eid}").del() }
            m.store["ap_emp"] = m.eid; m.store["ap_cred_${m.eid}"] = cred
            m.emp = m.ref("employees/${m.eid}").node()
            statusColor = C.Green; status = "✅ تم التفعيل — جاري التحميل..."
            delay(700)
            onDone()
        }
    }

    // previous approval from the manager for this device?
    LaunchedEffect(Unit) {
        runCatching {
            val b = m.ref("deviceBypassRequests/${m.eid}").node()
            if (b.s("status") == "approved") { bypassApproved = true; bypassColor = C.Green; bypassMsg = "✅ موافقة المدير مُفعّلة — ضع بصمتك الآن" }
        }
    }
    if (waiting) DisposableEffect(Unit) {
        val r = m.ref("deviceBypassRequests/${m.eid}/status")
        val l = object : ValueEventListener {
            override fun onDataChange(sn: DataSnapshot) {
                when (sn.value) {
                    "approved" -> { waiting = false; bypassApproved = true; bypassColor = C.Green; bypassMsg = "✅ وافق المدير — ضع بصمتك الآن"; showBypassBtn = false; activate() }
                    "rejected" -> { waiting = false; bypassColor = C.Red; bypassMsg = "❌ رفض المدير الطلب — تواصل مع مديرك" }
                }
            }
            override fun onCancelled(e: DatabaseError) {}
        }
        r.addValueEventListener(l)
        onDispose { r.removeEventListener(l) }
    }

    CenterScreen {
        Logo(m.info.s("logo"))
        Spacer(Modifier.height(12.dp))
        Text("تفعيل حسابك", fontSize = 22.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.height(12.dp))
        BCard {
            InfoRow("الاسم", emp.s("name"))
            InfoRow("الرقم الوظيفي", emp.s("empId"))
            InfoRow("الوظيفة", emp.s("role").ifBlank { "--" })
            InfoRow("الموقع", emp.s("warehouseName").ifBlank { "--" })
        }
        Spacer(Modifier.height(24.dp))
        FpButton(if (status.startsWith("✅")) "✅" else "🫆", scanning = busy) { activate() }
        Spacer(Modifier.height(12.dp))
        Text(status, color = statusColor, textAlign = TextAlign.Center, fontSize = 14.sp)
        if (showBypassBtn) {
            Spacer(Modifier.height(10.dp))
            Btn("📨 طلب موافقة المدير لهذا الجهاز", color = C.Blue) {
                showBypassBtn = false; bypassColor = C.Gold; bypassMsg = "⏳ جاري إرسال الطلب للمدير..."
                scope.task {
                    m.ref("deviceBypassRequests/${m.eid}").put(mapOf("status" to "pending", "name" to emp.s("name"), "uid" to m.eid, "timestamp" to System.currentTimeMillis()))
                    bypassMsg = "📨 تم إرسال الطلب — انتظر موافقة المدير..."; waiting = true
                }
            }
        }
        bypassMsg?.let { Spacer(Modifier.height(10.dp)); Text(it, color = bypassColor, textAlign = TextAlign.Center) }
        Spacer(Modifier.height(20.dp))
        GhostBtn("↩ رجوع") { onBack() }
    }
}

/** s-wh: pick the site (shown after logout), then the saved account logs in with the fingerprint. */
@Composable
fun WarehousesScreen(m: EmpModel, onEnter: () -> Unit, onNewAccount: () -> Unit) {
    var list by remember { mutableStateOf<List<Pair<String, Node>>?>(null) }
    var err by remember { mutableStateOf(false) }
    var sel by remember { mutableStateOf<String?>(null) }
    var pinFor by remember { mutableStateOf<String?>(null) }
    val scope = rememberScope()
    LaunchedEffect(Unit) {
        runCatching {
            list = m.ref("warehouses").list().filter { it.second["active"] != false }
            val emp = m.ref("employees/${m.eid}").node()
            m.emp = emp
            if (list!!.any { it.first == emp.s("warehouseId") }) sel = emp.s("warehouseId")
        }.onFailure { err = true; list = emptyList() }
    }
    Column(Modifier.padding(top = 40.dp, start = 16.dp, end = 16.dp, bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Logo(m.info.s("logo"), 48)
        Spacer(Modifier.height(10.dp))
        Text(m.info.s("nameAr").ifBlank { m.info.s("name") }.ifBlank { "نظام الحضور" }, fontSize = 20.sp, fontWeight = FontWeight.Black)
        Hint("اختر موقع عملك", size = 14)
        Spacer(Modifier.height(14.dp))
        when {
            list == null -> Spinner()
            err -> Text("خطأ في التحميل", color = C.Red)
            list!!.isEmpty() -> Text("لا توجد مواقع", color = C.Text2, modifier = Modifier.padding(40.dp))
            else -> LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxWidth().height(320.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(list!!) { (id, wh) ->
                    BCard(border = if (sel == id) C.Gold else C.Border, onClick = { sel = id }) {
                        Text("🏢", fontSize = 30.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
                        Text(wh.s("name"), fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterHorizontally), textAlign = TextAlign.Center)
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Btn("دخول ←", enabled = sel != null) {
            // enterWarehouse(): a saved account goes to the fingerprint login, otherwise the site PIN
            if (m.store["ap_emp"] == m.eid && BioKey.credIdOf(m.alias) != null) onEnter() else pinFor = sel
        }
        Spacer(Modifier.height(8.dp))
        GhostBtn("👤 الدخول بحساب آخر / تسجيل الخروج من هذا الجهاز") { onNewAccount() }
    }
    pinFor?.let { wid ->
        var pin by remember { mutableStateOf("") }
        var pinErr by remember { mutableStateOf<String?>(null) }
        androidx.compose.ui.window.Dialog(onDismissRequest = { pinFor = null }) {
            BCard {
                Text("🔐 رمز الموقع", fontWeight = FontWeight.Black, fontSize = 18.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
                PinPad(pin, pinErr, onKey = { k ->
                    pin += k
                    if (pin.length >= 4) scope.task {
                        val wh = m.ref("warehouses/$wid").node()
                        if (pin == wh.s("pin").ifBlank { "0000" }) {
                            pinFor = null
                            // the old self-registration is replaced by accounts the manager creates
                            Ui.toast("لا يوجد حساب مفعّل على هذا الجهاز — سجّل الدخول باسم المستخدم والرقم السري من مديرك")
                            onNewAccount()
                        } else { pinErr = "رمز خاطئ — حاول مجدداً"; pin = "" }
                    }
                }, onDel = { pin = pin.dropLast(1) })
                GhostBtn("إلغاء", Modifier.align(Alignment.CenterHorizontally)) { pinFor = null }
            }
        }
    }
}

/** s-login: fingerprint login for a saved account (loginWithBio). */
@Composable
fun BioLoginScreen(act: MainActivity, m: EmpModel, onOk: () -> Unit, onReplaced: () -> Unit, onBack: () -> Unit) {
    val scope = rememberScope()
    var status by remember { mutableStateOf("اضغط على البصمة لتسجيل الدخول") }
    var busy by remember { mutableStateOf(false) }
    CenterScreen {
        Logo(m.info.s("logo"))
        Spacer(Modifier.height(14.dp))
        Text("مرحباً ${m.emp.s("name")}", fontSize = 22.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.height(30.dp))
        FpButton("🫆", scanning = busy) {
            if (busy) return@FpButton
            busy = true; status = "جاري التحقق..."
            scope.task(onError = { e ->
                busy = false
                if (e is BioError && e.kind == "DeviceReplaced") { Ui.err("تم استبدال الجهاز — أعد التسجيل"); onReplaced() }
                else status = "فشل التحقق — حاول مرة أخرى"
            }) {
                m.verifyBio(act)
                status = "✅ تم التحقق — جاري التحميل..."
                onOk()
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(status, color = C.Text2)
        Spacer(Modifier.height(20.dp))
        GhostBtn("↩ رجوع") { onBack() }
    }
}
