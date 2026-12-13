package com.hudhur.seller

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import com.hudhur.core.data.put
import com.hudhur.core.data.read
import com.hudhur.core.ui.BasmaTheme
import com.hudhur.core.ui.C
import com.hudhur.core.ui.CenterScreen
import com.hudhur.core.ui.Confirm
import com.hudhur.core.ui.ConnectionSetupScreen
import com.hudhur.core.ui.DirLoginScreen
import com.hudhur.core.ui.GhostBtn
import com.hudhur.core.ui.Hint
import com.hudhur.core.ui.IconTxt
import com.hudhur.core.ui.Logo
import com.hudhur.core.ui.PinPad
import com.hudhur.core.ui.Spinner
import com.hudhur.core.ui.TopBar
import com.hudhur.core.ui.Ui
import com.hudhur.core.ui.rememberScope
import com.hudhur.core.ui.task
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

sealed interface SScr {
    data object Setup : SScr
    data object Splash : SScr
    data object Login : SScr
    data object Register : SScr
    data class Pin(val m: SellerModel) : SScr
    data class Main(val m: SellerModel) : SScr
}

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { BasmaTheme { SellerRoot() } }
    }
}

const val SESSION_MS = 3_600_000L

fun whatsapp(ctx: android.content.Context, msg: String) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/?text=" + Uri.encode(msg))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

@Composable
fun SellerRoot() {
    val ctx = androidx.compose.ui.platform.LocalContext.current.applicationContext
    var scr by remember { mutableStateOf<SScr>(if (Fb.directoryConfig(ctx) == null) SScr.Setup else SScr.Splash) }

    fun model() = SellerModel(ctx, Accounts.directoryApp(ctx))
    fun logout() { runCatching { Fb.auth(Accounts.directoryApp(ctx)).signOut() }; scr = SScr.Login }
    suspend fun checkOwner(m: SellerModel) {
        val owner = m.db.getReference("seller/owner").read().value as? String
        if (owner != m.uid) { Fb.auth(m.dirApp).signOut(); throw AppError("هذا الحساب ليس حساب المورّد") }
    }
    fun afterLogin(m: SellerModel): SScr {
        val s = m.store.long("seller_session")
        return if (s > 0 && System.currentTimeMillis() - s < SESSION_MS) SScr.Main(m) else SScr.Pin(m)
    }

    when (val s = scr) {
        SScr.Setup -> ConnectionSetupScreen { scr = SScr.Splash }
        SScr.Splash -> {
            LaunchedEffect(Unit) {
                scr = runCatching {
                    val app = Accounts.directoryApp(ctx)
                    if (Fb.auth(app).currentUser == null) SScr.Login else afterLogin(model())
                }.getOrElse { SScr.Login }
            }
            CenterScreen { Logo("💼"); Spacer(Modifier.height(16.dp)); Text("بصمة — لوحة المورّد", fontSize = 22.sp, fontWeight = FontWeight.Black); Spinner() }
        }
        SScr.Login -> DirLoginScreen("💼", "دخول المورّد", "حساب المورّد في الدليل المركزي", onLogin = { u, p ->
            val app = Accounts.directoryApp(ctx)
            Fb.auth(app).signInWithEmailAndPassword(Fb.email(u), p).await()
            val m = model(); checkOwner(m)
            scr = afterLogin(m)
        }) {
            GhostBtn("✨ أول مرة؟ إنشاء حساب المورّد") { scr = SScr.Register }
            if (!Fb.directoryBuiltIn()) GhostBtn("⚙️ تغيير إعدادات الاتصال") { Fb.clearDirectoryConfig(ctx); scr = SScr.Setup }
        }
        SScr.Register -> DirLoginScreen("✨", "إنشاء حساب المورّد", "يُنشأ مرة واحدة فقط — اختر اسم مستخدم (حروف إنجليزية وأرقام) ورقماً سرياً قوياً (6 أحرف على الأقل)", onLogin = { u, p ->
            if (!Regex("^[a-z0-9._-]{3,30}$").matches(u.lowercase())) throw AppError("اسم المستخدم: حروف إنجليزية وأرقام فقط (3 أحرف على الأقل)")
            if (p.length < 6) throw AppError("الرقم السري 6 أحرف على الأقل")
            val app = Accounts.directoryApp(ctx)
            val auth = Fb.auth(app)
            val user = auth.createUserWithEmailAndPassword(Fb.email(u), p).await().user!!
            try {
                Fb.db(app).getReference("seller/owner").put(user.uid)
            } catch (e: Exception) {
                runCatching { user.delete().await() }; auth.signOut()
                throw AppError("يوجد حساب مورّد مسجّل مسبقاً لهذا النظام — سجّل الدخول به")
            }
            Ui.ok("تم إنشاء حساب المورّد ✅ احفظ اسم المستخدم والرقم السري")
            scr = SScr.Pin(model())
        }) { GhostBtn("← رجوع لتسجيل الدخول") { scr = SScr.Login } }
        is SScr.Pin -> SellerPin(s.m, onOk = { s.m.store.putLong("seller_session", System.currentTimeMillis()); scr = SScr.Main(s.m) }, onLogout = { logout() })
        is SScr.Main -> SellerMain(s.m, onLock = { s.m.store.putLong("seller_session", 0); scr = SScr.Pin(s.m) }, onLogout = { s.m.store.putLong("seller_session", 0); logout() })
    }
}

@Composable
fun SellerPin(m: SellerModel, onOk: () -> Unit, onLogout: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    var stored by remember { mutableStateOf<String?>(null) }
    var isNew by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf(false) }
    val scope = rememberScope()
    LaunchedEffect(Unit) {
        runCatching { m.ref("auth/pin").read().value as? String }.onSuccess { stored = it.orEmpty(); isNew = it.isNullOrEmpty() }
            .onFailure { err = "خطأ في الاتصال — تحقق من الإنترنت" }
    }
    CenterScreen {
        Logo("💼")
        Spacer(Modifier.height(12.dp))
        Text("لوحة المورّد", fontSize = 20.sp, fontWeight = FontWeight.Black)
        Text(if (isNew) "مرحباً! أنشئ رمز دخولك الأول" else "أدخل رمز الدخول", color = C.Text2)
        if (isNew) Hint("اختر رمزاً من 4 إلى 6 أرقام", C.Gold)
        Spacer(Modifier.height(16.dp))
        PinPad(pin, err, onKey = { k ->
            if (pin.length >= 6) return@PinPad
            err = null; pin += k
            val sp = stored ?: return@PinPad
            if (pin.length >= 4) scope.launch {
                delay(120)
                if (isNew) {
                    scope.task { m.ref("auth/pin").put(pin); isNew = false; onOk() }
                } else when {
                    pin == sp -> onOk()
                    pin.length >= 6 || pin.length >= maxOf(sp.length, 4) -> { err = "رمز غير صحيح"; pin = "" }
                }
            }
        }, onDel = { pin = pin.dropLast(1); err = null })
        Spacer(Modifier.height(10.dp))
        GhostBtn("🚪 تسجيل الخروج") { ask = true }
    }
    if (ask) Confirm("تسجيل الخروج", "هل تريد تسجيل الخروج من حساب المورّد على هذا الجهاز؟", onOk = onLogout) { ask = false }
}

val SPAGES = listOf(
    "dash" to "📊 لوحة التحكم", "companies" to "🏢 الشركات", "new" to "➕ شركة جديدة", "revenue" to "💰 الإيرادات",
    "notifs" to "🔔 الإشعارات", "backup" to "🛡 النسخ الاحتياطي", "settings" to "⚙️ الإعدادات",
)

@Composable
fun SellerMain(m: SellerModel, onLock: () -> Unit, onLogout: () -> Unit) {
    var page by remember { mutableStateOf("dash") }
    var reload by remember { mutableIntStateOf(0) }
    var open by remember { mutableStateOf<String?>(null) }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberScope()
    LaunchedEffect(Unit) {
        Backup.schedule(m.ctx, SellerBackupWorker::class.java, "seller_all")
        runCatching { m.db.getReference("seller").keepSynced(true) }
    }
    val go: (String) -> Unit = { page = it; reload++ }
    ModalNavigationDrawer(drawerState = drawer, drawerContent = {
        ModalDrawerSheet(drawerContainerColor = C.Surface) {
            Column(Modifier.statusBarsPadding().verticalScroll(rememberScrollState()).padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("💼", fontSize = 30.sp); Spacer(Modifier.width(8.dp))
                    Text("لوحة المورّد", fontWeight = FontWeight.Black, fontSize = 17.sp)
                }
                Spacer(Modifier.height(12.dp))
                SPAGES.forEach { (k, v) ->
                    Text(v, Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (page == k) C.Gold.copy(.15f) else C.Surface)
                        .clickable { go(k); scope.launch { drawer.close() } }.padding(12.dp), color = if (page == k) C.Gold else C.Text, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(12.dp))
                GhostBtn("🔒 قفل") { onLock() }
                GhostBtn("🚪 تسجيل الخروج", color = C.Red) { onLogout() }
            }
        }
    }) {
        Column(Modifier.fillMaxSize()) {
            TopBar(SPAGES.firstOrNull { it.first == page }?.second?.drop(2)?.trim() ?: "", "بصمة — المورّد", start = { IconTxt("☰") { scope.launch { drawer.open() } } }) {
                IconTxt("↻") { reload++ }
            }
            Box(Modifier.weight(1f)) {
                when (page) {
                    "dash" -> DashPage(m, reload) { open = it }
                    "companies" -> CompaniesPage(m, reload) { open = it }
                    "new" -> NewCompanyPage(m) { go("companies") }
                    "revenue" -> RevenuePage(m, reload)
                    "notifs" -> NotifsPage(m, reload)
                    "backup" -> SellerBackupPage(m, reload)
                    "settings" -> SellerSettingsPage(m)
                }
            }
        }
    }
    open?.let { cid -> CompanyPanel(m, cid, onClose = { open = null; reload++ }) }
}

@Composable
fun CenterText(t: String) = Text(t, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = C.Text2)
