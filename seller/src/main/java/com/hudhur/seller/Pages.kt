package com.hudhur.seller

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.hudhur.core.backup.Backup
import com.hudhur.core.backup.BackupHeader
import com.hudhur.core.data.AppError
import com.hudhur.core.data.FbConfig
import com.hudhur.core.data.Node
import com.hudhur.core.data.add
import com.hudhur.core.data.b
import com.hudhur.core.data.children
import com.hudhur.core.data.l
import com.hudhur.core.data.node
import com.hudhur.core.data.patch
import com.hudhur.core.data.put
import com.hudhur.core.data.s
import com.hudhur.core.logic.T
import com.hudhur.core.ui.BCard
import com.hudhur.core.ui.Badge
import com.hudhur.core.ui.Btn
import com.hudhur.core.ui.C
import com.hudhur.core.ui.Confirm
import com.hudhur.core.ui.CopyRow
import com.hudhur.core.ui.DateField
import com.hudhur.core.ui.Empty
import com.hudhur.core.ui.Field
import com.hudhur.core.ui.GhostBtn
import com.hudhur.core.ui.Hint
import com.hudhur.core.ui.InfoRow
import com.hudhur.core.ui.Page
import com.hudhur.core.ui.Row2
import com.hudhur.core.ui.SectionTitle
import com.hudhur.core.ui.Select
import com.hudhur.core.ui.Spinner
import com.hudhur.core.ui.Stat
import com.hudhur.core.ui.TimeField
import com.hudhur.core.ui.Ui
import com.hudhur.core.ui.rememberScope
import com.hudhur.core.ui.task
import java.io.File
import java.time.YearMonth

private fun statusColor(s: String) = when (s) { "active" -> C.Green; "suspended" -> C.Red; else -> C.Text2 }
private fun dateAr(ms: Long) = if (ms <= 0) "--" else T.dateMs(ms)

// ==================== DASHBOARD ====================
@Composable
fun DashPage(m: SellerModel, reload: Int, onOpen: (String) -> Unit) {
    var loaded by remember { mutableStateOf(false) }
    var mrr by remember { mutableLongStateOf(0L) }
    LaunchedEffect(reload) {
        runCatching { m.loadAll(); mrr = m.mrr() }.onFailure { Ui.err("خطأ في التحميل") }
        loaded = true
        runCatching { m.refreshLiveCounts() }
    }
    Page {
        if (!loaded) { Spinner(); return@Page }
        val cs = m.companies.values.toList()
        Row2 { Stat("$$mrr", "إيرادات الشهر", C.Gold, Modifier.weight(1f)); Stat("${cs.count { it.status == "active" }}", "شركات نشطة", C.Green, Modifier.weight(1f)) }
        Row2 { Stat("${cs.count { it.status == "expired" }}", "منتهية", C.Red, Modifier.weight(1f)); Stat("${cs.sumOf { it.empCount }}", "إجمالي الموظفين", C.Blue, Modifier.weight(1f)) }
        SectionTitle("🔔 التنبيهات")
        val week = System.currentTimeMillis() + 7 * 86_400_000L
        val alerts = cs.filter { (it.status == "active" && it.expiresAt in 1 until week) || it.status == "suspended" }
        if (alerts.isEmpty()) Text("✅ لا توجد تنبيهات", color = C.Green, fontSize = 14.sp)
        alerts.forEach { c ->
            BCard(border = if (c.status == "suspended") C.Red else C.Orange, onClick = { onOpen(c.id) }) {
                if (c.status == "suspended") { Text("⛔ ${c.name} — معلّقة", fontWeight = FontWeight.Bold); Hint("بحاجة لمراجعة") }
                else {
                    val days = Math.ceil((c.expiresAt - System.currentTimeMillis()) / 86_400_000.0).toInt()
                    Text("⏰ ${c.name} — اشتراك ينتهي خلال $days يوم", fontWeight = FontWeight.Bold); Hint(dateAr(c.expiresAt))
                }
            }
        }
        SectionTitle("🏢 الشركات")
        if (cs.isEmpty()) Empty("🏢", "لا توجد شركات بعد — أضف أول شركة")
        cs.take(8).forEach { c ->
            BCard(onClick = { onOpen(c.id) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(c.info.s("logo").ifBlank { "🏢" }, fontSize = 24.sp)
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(c.name, fontWeight = FontWeight.Bold, fontSize = 14.sp); Hint("📅 سنوي | غير محدود", size = 11)
                    }
                    Text("${c.empCount} موظف", color = C.Gold, fontSize = 12.sp); Spacer8()
                    Badge(c.statusText.drop(2), statusColor(c.status))
                }
            }
        }
    }
}

@Composable private fun Spacer8() = androidx.compose.foundation.layout.Spacer(Modifier.width(8.dp))

// ==================== COMPANIES ====================
@Composable
fun CompaniesPage(m: SellerModel, reload: Int, onOpen: (String) -> Unit) {
    val scope = rememberScope()
    var q by remember { mutableStateOf("") }
    var st by remember { mutableStateOf("all") }
    var loaded by remember { mutableStateOf(false) }
    var del by remember { mutableStateOf<Company?>(null) }
    LaunchedEffect(reload) {
        runCatching { m.loadAll() }.onFailure { Ui.err("خطأ") }; loaded = true
        runCatching { m.refreshLiveCounts() }
    }
    Page {
        Field(q, { q = it }, "🔍 بحث بالاسم")
        Select("الحالة", listOf("all" to "الكل", "active" to "نشطة", "expired" to "منتهية", "suspended" to "معلّقة"), st, { st = it })
        if (!loaded) { Spinner(); return@Page }
        val list = m.companies.values.filter { c ->
            (q.isBlank() || c.info.s("nameAr").contains(q, true) || c.info.s("nameEn").contains(q, true)) && (st == "all" || c.status == st)
        }
        if (list.isEmpty()) Empty("🏢", "لا توجد شركات")
        list.forEach { c ->
            val expColor = when { c.expiresAt in 1 until System.currentTimeMillis() -> C.Red; c.expiresAt in 1 until System.currentTimeMillis() + 7 * 86_400_000L -> C.Orange; else -> C.Text2 }
            BCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(c.info.s("logo").ifBlank { "🏢" }, fontSize = 34.sp)
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(c.name, fontWeight = FontWeight.Black, fontSize = 16.sp)
                        Hint(c.info.s("nameEn"))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Badge("📅 سنوي", C.Purple); Badge(c.statusText, statusColor(c.status))
                            if (c.info.s("industry").isNotBlank()) Badge(c.info.s("industry"), C.Blue)
                        }
                    }
                }
                Row2 {
                    Stat("${c.empCount}", "موظف", C.Text, Modifier.weight(1f)); Stat("∞", "غير محدود", C.Gold, Modifier.weight(1f)); Stat("$$YEAR_PRICE", "سنوياً", C.Green, Modifier.weight(1f))
                }
                Hint("الانتهاء: " + dateAr(c.expiresAt), expColor)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Btn("👁 عرض", Modifier.weight(1f), C.Purple, small = true) { onOpen(c.id) }
                    if (c.status == "active") Btn("⛔ تعليق", Modifier.weight(1f), C.Red, small = true) {
                        scope.task(onError = { Ui.err("خطأ: " + it.message) }) { m.setStatus(c.id, "suspended"); Ui.toast("تم تعليق الشركة") }
                    } else Btn("✅ تفعيل", Modifier.weight(1f), C.Green, small = true) {
                        scope.task(onError = { Ui.err("خطأ: " + it.message) }) { m.setStatus(c.id, "active"); Ui.ok("تم تفعيل الشركة") }
                    }
                    Btn("🗑", Modifier.width(56.dp), C.Surface, small = true) { del = c }
                }
            }
        }
    }
    del?.let { c ->
        var typed by remember(c.id) { mutableStateOf("") }
        AlertDialog(onDismissRequest = { del = null }, containerColor = C.Card, title = { Text("حذف الشركة", fontWeight = FontWeight.Black) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("هل أنت متأكد من حذف \"${c.name}\"؟ سيتم حذف جميع بيانات الشركة نهائياً وإيقاف كل حسابات الدخول.")
                Hint("تُحفظ نسخة أخيرة مشفّرة على هذا الموبايل قبل الحذف.", C.Gold)
                Field(typed, { typed = it }, "اكتب اسم الشركة للتأكيد")
            }
        }, confirmButton = { TextButton({
            if (typed.trim() != c.name) { Ui.err("اكتب اسم الشركة كما هو للتأكيد"); return@TextButton }
            del = null
            scope.task("جاري حذف الشركة...") { m.deleteCompany(c.id) { Ui.showLoading(it) }; Ui.ok("تم حذف الشركة") }
        }) { Text("حذف", color = C.Red) } }, dismissButton = { TextButton({ del = null }) { Text("إلغاء", color = C.Text2) } })
    }
}

/** Full-screen panel (the old side panel). */
@Composable
fun Sheet(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(C.Bg)) {
            Row(Modifier.fillMaxWidth().background(C.Card).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), fontWeight = FontWeight.Black, fontSize = 17.sp, color = C.Gold)
                GhostBtn("✕ إغلاق", onClick = onClose)
            }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        }
    }
}

@Composable
fun CredsDialog(title: String, companyName: String, c: SellerModel.MgrCreds, onClose: () -> Unit) {
    val ctx = LocalContext.current
    AlertDialog(onDismissRequest = {}, containerColor = C.Card, title = { Text(title, fontWeight = FontWeight.Black) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("شركة: $companyName", color = C.Gold)
            CopyRow("👤 اسم المستخدم", c.username)
            CopyRow("🔑 الرقم السري", c.password)
            Hint("احفظ هذه البيانات — يمكنك رؤيتها لاحقاً من لوحة الشركة.")
        }
    }, confirmButton = {
        TextButton({
            whatsapp(ctx, "🎉 مرحباً!\n\nتم تفعيل نظام الحضور الذكي لشركة *$companyName*\n\n📲 حمّل تطبيق \"المدير\"، وسجّل دخولك بهذه البيانات:\n\n👤 اسم المستخدم: ${c.username}\n🔑 الرقم السري: ${c.password}\n\nبالتوفيق!")
        }) { Text("📲 واتساب", color = C.Green) }
    }, dismissButton = { TextButton(onClose) { Text("إغلاق", color = C.Text2) } })
}

@Composable
fun CompanyPanel(m: SellerModel, cid: String, onClose: () -> Unit) {
    val scope = rememberScope()
    val ctx = LocalContext.current
    val c = m.companies[cid] ?: run { onClose(); return }
    var showPw by remember { mutableStateOf(false) }
    var creds by remember { mutableStateOf<SellerModel.MgrCreds?>(null) }
    var askReset by remember { mutableStateOf(false) }
    var pinDlg by remember { mutableStateOf(false) }
    var r by remember { mutableIntStateOf(0) }
    var files by remember { mutableStateOf<List<File>>(emptyList()) }
    LaunchedEffect(r) { files = Backup.list(ctx, cid) }
    val i = c.info
    Sheet(c.name, onClose) {
        BCard {
            SectionTitle("معلومات الشركة")
            Text(i.s("logo").ifBlank { "🏢" }, Modifier.fillMaxWidth(), fontSize = 48.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            InfoRow("الاسم (عربي)", i.s("nameAr").ifBlank { "--" })
            InfoRow("الاسم (إنجليزي)", i.s("nameEn").ifBlank { "--" })
            InfoRow("القطاع", i.s("industry").ifBlank { "--" })
            InfoRow("الاستضافة", if (c.shared) "⚡ مشترك" else "👑 مستقل (Firebase خاص)")
            InfoRow("الخطة", "📅 سنة كاملة — $$YEAR_PRICE")
            InfoRow("الموظفون", "${c.empCount} (غير محدود)")
            InfoRow("الحالة", c.statusText, statusColor(c.status))
            InfoRow("الانتهاء", if (c.expiresAt <= 0) "♾️ بلا انتهاء" else dateAr(c.expiresAt))
            InfoRow("البريد", i.s("adminEmail").ifBlank { "--" })
            InfoRow("الهاتف", i.s("adminPhone").ifBlank { "--" })
        }
        BCard {
            SectionTitle("💳 تجديد الاشتراك")
            Btn("📅 تجديد سنة كاملة — $$YEAR_PRICE", color = C.Purple) {
                scope.task("جاري تجديد الاشتراك...") { m.renew(cid); Ui.ok("تم التجديد حتى ${dateAr(m.companies[cid]?.expiresAt ?: 0)}") }
            }
        }
        BCard {
            SectionTitle("🔐 بيانات دخول المدير")
            InfoRow("اسم المستخدم", i.s("managerUsername").ifBlank { "--" })
            InfoRow("الرقم السري", if (i.s("managerPassword").isBlank()) "--" else if (showPw) i.s("managerPassword") else "••••••••")
            if (i.s("managerPassword").isNotBlank()) Row2 {
                Btn("👁️ إظهار/إخفاء", Modifier.weight(1f), C.Blue, small = true) { showPw = !showPw }
                Btn("📲 واتساب", Modifier.weight(1f), C.Green, small = true) {
                    whatsapp(ctx, "🔑 بيانات دخول شركة *${c.name}*\n\n👤 اسم المستخدم: ${i.s("managerUsername")}\n🔑 الرقم السري: ${i.s("managerPassword")}")
                }
            }
        }
        BCard {
            SectionTitle("إجراءات سريعة")
            if (c.status == "active") Btn("⛔ تعليق", color = C.Red) { scope.task { m.setStatus(cid, "suspended"); Ui.toast("تم تعليق الشركة"); onClose() } }
            else Btn("✅ تفعيل", color = C.Green) { scope.task { m.setStatus(cid, "active"); Ui.ok("تم تفعيل الشركة"); onClose() } }
            Btn("🔑 إعادة تعيين بيانات الدخول", color = C.Surface) { askReset = true }
            Btn("🔢 إعادة تعيين رمز PIN للمدير", color = C.Surface) { pinDlg = true }
            Btn("🔄 مزامنة البيانات مع مشروع الزبون", color = C.Blue) {
                scope.task("جاري مزامنة البيانات مع مشروع الزبون...") {
                    if (m.sync(cid)) Ui.ok("✅ تمت المزامنة! جرّب تسجيل دخول المدير الآن") else Ui.toast("بيانات الشركة موجودة أصلاً بمشروعها — لا حاجة للمزامنة")
                }
            }
        }
        BCard {
            SectionTitle("🛡 نسخ بيانات الشركة على موبايلك")
            Hint("آخر نسخة: " + Backup.lastBackup(ctx, cid).let { if (it > 0) T.dateTimeMs(it) else "لا توجد" })
            Btn("💾 نسخ الآن", color = C.Green) { scope.task("جاري النسخ...") { val f = m.backup(c); Ui.ok("تم: ${f.name}"); r++ } }
            files.take(5).forEach { f ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(T.dateTimeMs(f.lastModified()), Modifier.weight(1f), fontSize = 13.sp)
                    GhostBtn("📤 مشاركة", color = C.Blue) { shareFile(ctx, f) }
                }
            }
        }
    }
    if (askReset) Confirm("إعادة تعيين بيانات الدخول", "سيتم توليد اسم مستخدم ورقم سري جديدين للمدير، ويتوقف حساب الدخول القديم. هل تريد المتابعة؟", onOk = {
        askReset = false
        scope.task("جاري توليد بيانات دخول جديدة...") { creds = m.resetManagerCredentials(cid) }
    }) { askReset = false }
    if (pinDlg) {
        var p by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { pinDlg = false }, containerColor = C.Card, title = { Text("رمز PIN الجديد للمدير") },
            text = { Field(p, { v -> p = v.filter { it.isDigit() }.take(6) }, "4-6 أرقام", number = true) },
            confirmButton = { TextButton({
                if (p.length < 4) { Ui.err("رمز غير صالح"); return@TextButton }
                pinDlg = false
                scope.task { m.resetAdminPin(cid, p); Ui.ok("تم إعادة تعيين الرمز السري") }
            }) { Text("حفظ", color = C.Gold) } }, dismissButton = { TextButton({ pinDlg = false }) { Text("إلغاء", color = C.Text2) } })
    }
    creds?.let { CredsDialog("🔑 بيانات دخول جديدة", c.name, it) { creds = null } }
}

fun shareFile(ctx: android.content.Context, f: File) {
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
        type = "application/octet-stream"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }, f.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

// ==================== NEW COMPANY ====================
@Composable
fun NewCompanyPage(m: SellerModel, onDone: () -> Unit) {
    val scope = rememberScope()
    var nameAr by remember { mutableStateOf("") }; var nameEn by remember { mutableStateOf("") }
    var logo by remember { mutableStateOf("🏭") }; var industry by remember { mutableStateOf(INDUSTRIES.first().first) }
    var pin by remember { mutableStateOf("") }; var email by remember { mutableStateOf("") }; var phone by remember { mutableStateOf("") }
    var shared by remember { mutableStateOf(false) }
    var cfgText by remember { mutableStateOf("") }
    var ciF by remember { mutableStateOf("08:00") }; var ciT by remember { mutableStateOf("09:00") }
    var coF by remember { mutableStateOf("16:00") }; var coT by remember { mutableStateOf("17:00") }
    var wh by remember { mutableStateOf("") }
    val whs = remember { mutableStateListOf<String>() }
    var done by remember { mutableStateOf<Pair<String, SellerModel.MgrCreds>?>(null) }
    Page {
        BCard {
            SectionTitle("🏢 بيانات الشركة")
            Field(nameAr, { nameAr = it }, "اسم الشركة (عربي) *")
            Field(nameEn, { nameEn = it }, "اسم الشركة (إنجليزي) *")
            Hint("الشعار")
            EMOJIS.chunked(8).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { e ->
                        Text(e, Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(if (e == logo) C.Gold.copy(.25f) else C.Surface)
                            .border(1.dp, if (e == logo) C.Gold else C.Border, RoundedCornerShape(10.dp)).clickable { logo = e }.padding(6.dp), fontSize = 20.sp)
                    }
                }
            }
            Field(logo, { logo = it.take(4) }, "أو اكتب رمزاً تعبيرياً")
            Select("القطاع", INDUSTRIES, industry, { industry = it })
            Field(pin, { v -> pin = v.filter { it.isDigit() }.take(6) }, "رمز PIN للمدير (4-6 أرقام) *", number = true)
            Field(email, { email = it }, "بريد المسؤول (اختياري)")
            Field(phone, { phone = it }, "هاتف المسؤول (اختياري)")
        }
        BCard(border = C.Gold) {
            SectionTitle("📅 الخطة")
            Text("📅 سنة كاملة", color = C.Gold, fontSize = 20.sp, fontWeight = FontWeight.Black)
            Hint("موظفون غير محدودين — $YEAR_PRICE$ كل سنة", size = 15)
        }
        BCard {
            SectionTitle("🔥 الاستضافة")
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { shared = false }) {
                RadioButton(!shared, { shared = false }, colors = RadioButtonDefaults.colors(selectedColor = C.Gold))
                Column { Text("👑 Firebase خاص بالشركة (موصى به)", fontWeight = FontWeight.Bold); Hint("بيانات الشركة في مشروع مستقل تماماً عن باقي الشركات") }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { shared = true }) {
                RadioButton(shared, { shared = true }, colors = RadioButtonDefaults.colors(selectedColor = C.Gold))
                Column { Text("⚡ مشترك (على مشروع الدليل)", fontWeight = FontWeight.Bold); Hint("بدون إعداد — للتجربة أو الشركات الصغيرة") }
            }
            if (!shared) {
                Hint("أنشئ مشروع Firebase للشركة (Authentication: Email/Password + Realtime Database + القواعد) ثم الصق إعداداته هنا:", C.Gold)
                Field(cfgText, { cfgText = it }, "const firebaseConfig = { ... }", lines = 6)
            }
        }
        BCard {
            SectionTitle("⏰ أوقات الدوام")
            Row2 { TimeField("حضور — من", ciF, { ciF = it }, Modifier.weight(1f)); TimeField("حضور — إلى", ciT, { ciT = it }, Modifier.weight(1f)) }
            Row2 { TimeField("انصراف — من", coF, { coF = it }, Modifier.weight(1f)); TimeField("انصراف — إلى", coT, { coT = it }, Modifier.weight(1f)) }
        }
        BCard {
            SectionTitle("🏭 الفروع")
            Row2 {
                Field(wh, { wh = it }, "اسم الفرع", Modifier.weight(1f))
                Btn("+", Modifier.width(60.dp)) { if (wh.isNotBlank()) { whs.add(wh.trim()); wh = "" } }
            }
            if (whs.isEmpty()) Hint("إن لم تضف فروعاً يُنشأ \"الفرع الرئيسي\" تلقائياً (رمز الفرع: 1234)")
            whs.toList().forEachIndexed { idx, w ->
                Row(verticalAlignment = Alignment.CenterVertically) { Text("🏭 $w", Modifier.weight(1f)); GhostBtn("×", color = C.Red) { whs.removeAt(idx) } }
            }
        }
        Btn("🚀 إنشاء الشركة") {
            if (nameAr.isBlank() || nameEn.isBlank()) { Ui.err("أدخل اسم الشركة بالعربية والإنجليزية"); return@Btn }
            if (pin.length < 4) { Ui.err("أدخل رمز PIN للمدير (4 أرقام على الأقل)"); return@Btn }
            val cfg = if (shared) null else FbConfig.parseLoose(cfgText)
            if (!shared && (cfg == null || cfg.databaseURL.isBlank())) { Ui.err("يرجى لصق إعدادات Firebase الخاصة بالزبون كاملة (apiKey, databaseURL, projectId)"); return@Btn }
            scope.task("جاري إنشاء الشركة...") {
                val f = NewCompany(nameAr.trim(), nameEn.trim(), logo.ifBlank { "🏭" }, industry, pin, email.trim(), phone.trim(), shared, cfg, ciF, ciT, coF, coT, whs.toList())
                done = m.createCompany(f) { Ui.showLoading(it) }
                Ui.ok("تم إنشاء الشركة وحساب المدير بنجاح!")
            }
        }
    }
    done?.let { (_, c) -> CredsDialog("🎉 تم إنشاء الشركة", nameAr, c) { done = null; onDone() } }
}

// ==================== REVENUE ====================
@Composable
fun RevenuePage(m: SellerModel, reload: Int) {
    val scope = rememberScope()
    var r by remember { mutableIntStateOf(0) }
    var trans by remember { mutableStateOf<List<Node>?>(null) }
    var cid by remember { mutableStateOf("") }; var amount by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(T.dateStr()) }; var note by remember { mutableStateOf("") }
    LaunchedEffect(reload, r) {
        runCatching { m.loadAll(); trans = m.ref("transactions").node().children().map { it.second }.sortedByDescending { it.l("date") } }
            .onFailure { Ui.err("خطأ"); trans = emptyList() }
    }
    Page {
        val t = trans ?: run { Spinner(); return@Page }
        val now = YearMonth.parse(T.dateStr().take(7))
        val months = (11 downTo 0).map { now.minusMonths(it.toLong()).toString() }
        val monthly = months.associateWith { 0L }.toMutableMap()
        t.forEach { x ->
            val ms = x.l("date").takeIf { it > 0 } ?: x.l("createdAt")
            val k = if (ms > 0) T.dateMs(ms).take(7) else x.s("dateStr").take(7)
            if (k in monthly) monthly[k] = monthly[k]!! + x.l("amount")
        }
        val total = monthly.values.sum(); val month = monthly[months.last()] ?: 0
        val active = m.companies.values.count { it.status == "active" }
        Row2 { Stat("$$total", "إجمالي 12 شهراً", C.Gold, Modifier.weight(1f)); Stat("$$month", "هذا الشهر", C.Green, Modifier.weight(1f)); Stat(if (active > 0) "$" + (total / active) else "$0", "متوسط/شركة", C.Blue, Modifier.weight(1f)) }
        BCard {
            SectionTitle("📈 الإيرادات الشهرية")
            RevenueChart(months.map { it to (monthly[it] ?: 0L) })
        }
        BCard {
            SectionTitle("➕ تسجيل معاملة")
            Select("الشركة", listOf("" to "اختر شركة...") + m.companies.values.map { it.id to it.name }, cid, { cid = it })
            Row2 { Field(amount, { amount = it }, "المبلغ ($)", Modifier.weight(1f), number = true); DateField("التاريخ", date, { date = it }, Modifier.weight(1f)) }
            Field(note, { note = it }, "ملاحظة")
            Btn("💾 تسجيل") {
                val a = amount.toDoubleOrNull()
                if (cid.isBlank() || a == null || a <= 0 || date.isBlank()) { Ui.err("يرجى ملء الحقول المطلوبة"); return@Btn }
                scope.task(onError = { Ui.err("خطأ") }) {
                    val c = m.companies[cid]
                    val ms = java.time.LocalDate.parse(date).atStartOfDay(T.zone).toInstant().toEpochMilli()
                    m.ref("transactions").add(mapOf("companyId" to cid, "companyName" to (c?.name ?: ""), "plan" to (c?.info?.s("plan") ?: "yearly"),
                        "amount" to (if (a % 1.0 == 0.0) a.toLong() else a), "dateStr" to date, "date" to ms, "note" to note.trim(), "createdAt" to System.currentTimeMillis()))
                    Ui.ok("تم تسجيل المعاملة"); amount = ""; note = ""; r++
                }
            }
        }
        SectionTitle("آخر المعاملات")
        if (t.isEmpty()) Empty("💳", "لا توجد معاملات")
        t.take(20).forEach { x ->
            BCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(x.s("companyName").ifBlank { x.s("companyId").ifBlank { "--" } }, fontWeight = FontWeight.Bold)
                        Hint("📅 " + (if (x.s("note").contains("تجديد")) "تجديد سنوي" else "اشتراك سنوي") + " • " + x.s("dateStr").ifBlank { dateAr(x.l("date")) })
                        if (x.s("note").isNotBlank()) Hint(x.s("note"), size = 11)
                    }
                    Text("$" + x.s("amount").ifBlank { "0" }, color = C.Green, fontWeight = FontWeight.Black)
                }
            }
        }
    }
}

@Composable
fun RevenueChart(data: List<Pair<String, Long>>) {
    val max = (data.maxOfOrNull { it.second } ?: 0L).coerceAtLeast(1L)
    Canvas(Modifier.fillMaxWidth().height(200.dp)) {
        val padB = 24.dp.toPx(); val padT = 18.dp.toPx()
        val slot = size.width / data.size; val barW = slot * 0.65f
        val chartH = size.height - padB - padT
        val paint = android.graphics.Paint().apply { textAlign = android.graphics.Paint.Align.CENTER; isAntiAlias = true }
        data.forEachIndexed { i, (label, v) ->
            val x = i * slot + (slot - barW) / 2
            val h = v.toFloat() / max * chartH
            val y = padT + chartH - h
            if (h > 0) drawRoundRect(Brush.verticalGradient(listOf(Color(0xFFA855F7), Color(0xFF7C3AED)), y, y + h), Offset(x, y), Size(barW, h), CornerRadius(4.dp.toPx()))
            if (v > 0) { paint.color = 0xFFF5A623.toInt(); paint.textSize = 10.sp.toPx(); drawContext.canvas.nativeCanvas.drawText("$$v", x + barW / 2, y - 4, paint) }
            paint.color = 0xFF8892A4.toInt(); paint.textSize = 9.sp.toPx()
            drawContext.canvas.nativeCanvas.drawText(label.takeLast(2), x + barW / 2, size.height - 6, paint)
        }
    }
}

// ==================== NOTIFICATIONS ====================
@Composable
fun NotifsPage(m: SellerModel, reload: Int) {
    var items by remember { mutableStateOf<List<Pair<String, Node>>?>(null) }
    LaunchedEffect(reload) {
        val l = runCatching { m.ref("notifications").node().children().sortedByDescending { it.second.s("timestamp") } }.getOrElse { emptyList() }
        items = l
        val upd = l.filter { it.second.b("read") != true }.associate { "${it.first}/read" to true }
        if (upd.isNotEmpty()) runCatching { m.ref("notifications").patch(upd) }
    }
    Page {
        val l = items ?: run { Spinner(); return@Page }
        if (l.isEmpty()) Empty("🔕", "لا توجد إشعارات")
        l.forEach { (_, n) ->
            BCard(border = if (n.b("read") != true) C.Gold else C.Border) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(when (n.s("type")) { "new_company" -> "🏢"; "expiry" -> "⏰"; "backup" -> "🛡"; else -> "🔔" }, fontSize = 20.sp, modifier = Modifier.weight(1f))
                    Hint(T.dateTime(n.s("timestamp")), size = 11)
                }
                Text(n.s("message"), fontSize = 14.sp)
            }
        }
    }
}

// ==================== BACKUP (all companies) ====================
@Composable
fun SellerBackupPage(m: SellerModel, reload: Int) {
    val scope = rememberScope()
    val ctx = LocalContext.current
    var r by remember { mutableIntStateOf(0) }
    var target by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<Triple<String, BackupHeader, Node>?>(null) }
    var confirmText by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf(Backup.folder(ctx)) }
    LaunchedEffect(reload, r) { runCatching { m.loadAll() }; folder = Backup.folder(ctx) }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) { Backup.setFolder(ctx, uri); Ui.ok("تم اختيار مجلد النسخ ✅"); r++ }
    }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.task("جاري فتح النسخة...") {
            val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw AppError("تعذّر قراءة الملف")
            val cid = Backup.header(bytes).cid
            if (m.companies[cid] == null) throw AppError("هذه النسخة لشركة غير موجودة في قائمتك")
            val (h, d) = m.open(cid, bytes)
            pending = Triple(cid, h, d); confirmText = ""
        }
    }
    Page {
        BCard(border = C.Green) {
            SectionTitle("🛡 نسخ كل الشركات على موبايلك", C.Green)
            Hint("• يُحفظ يومياً تلقائياً ملف مشفّر لكل شركة على هذا الموبايل (آخر 30 نسخة لكل شركة).", C.Text, 13)
            Hint("• كل ملف مشفّر بمفتاح شركته فقط — لا يمكن استرجاعه في شركة أخرى.", C.Text, 13)
            Hint("آخر نسخ شامل: " + m.store.long("last_all_backup").let { if (it > 0) T.dateTimeMs(it) else "لا يوجد بعد" }, C.Gold, 13)
            Btn("💾 نسخ كل الشركات الآن", color = C.Green) {
                scope.task("جاري نسخ كل الشركات...") {
                    val (ok, bad) = m.backupAll()
                    if (bad.isEmpty()) Ui.ok("تم نسخ $ok شركة ✅") else Ui.err("تم نسخ $ok — تعذّر: " + bad.joinToString("، "))
                    r++
                }
            }
        }
        BCard {
            SectionTitle("📁 مجلد إضافي للنسخ (اختياري)")
            Hint("مثلاً مجلد على Google Drive — تُحفظ فيه نسخة من كل ملف تلقائياً.")
            Hint(if (folder != null) "✅ المجلد: " + (folder?.lastPathSegment ?: "") else "لم يتم اختيار مجلد", if (folder != null) C.Green else C.Text2)
            Row2 {
                Btn("📂 اختيار مجلد", Modifier.weight(1f), C.Blue) { pickFolder.launch(null) }
                if (folder != null) Btn("إلغاء المجلد", Modifier.weight(1f), C.Surface) { Backup.setFolder(ctx, null); r++ }
            }
        }
        BCard {
            SectionTitle("📥 استرجاع شركة من ملف")
            Hint("اختر ملف نسخة (.bsm) — يُسترجع في شركته فقط.")
            Btn("📥 اختيار ملف", color = C.Purple) { pickFile.launch(arrayOf("*/*")) }
        }
        SectionTitle("النسخ المحفوظة حسب الشركة")
        Select("الشركة", listOf("" to "اختر شركة...") + m.companies.values.map { it.id to it.name }, target, { target = it })
        if (target.isNotBlank()) {
            val files = remember(target, r) { Backup.list(ctx, target) }
            if (files.isEmpty()) Empty("🗂️", "لا توجد نسخ لهذه الشركة")
            files.forEach { f ->
                BCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(T.dateTimeMs(f.lastModified()), fontWeight = FontWeight.Bold, fontSize = 14.sp); Hint("${f.length() / 1024} KB") }
                        Btn("📤", Modifier.width(56.dp), C.Blue, small = true) { shareFile(ctx, f) }
                        Btn("↩️", Modifier.width(56.dp), C.Surface, small = true) {
                            scope.task("جاري فتح النسخة...") { val (h, d) = m.open(target, f.readBytes()); pending = Triple(target, h, d); confirmText = "" }
                        }
                    }
                }
            }
        }
    }
    pending?.let { (cid, h, data) ->
        AlertDialog(onDismissRequest = { pending = null }, containerColor = C.Card, title = { Text("↩️ استرجاع نسخة", fontWeight = FontWeight.Black) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("الشركة: ${h.companyName}"); Text("تاريخ النسخة: ${T.dateTimeMs(h.createdAt)}")
                Text("الموظفون في النسخة: ${(data["employees"] as? Map<*, *>)?.size ?: 0}")
                Text("⚠️ ستُستبدل بيانات الشركة الحالية ببيانات هذه النسخة (تُحفظ نسخة من الحالية أولاً).", color = C.Red, fontSize = 13.sp)
                Field(confirmText, { confirmText = it }, "اكتب: استرجاع")
            }
        }, confirmButton = { TextButton({
            if (confirmText.trim() != "استرجاع") { Ui.err("اكتب كلمة: استرجاع للتأكيد"); return@TextButton }
            pending = null
            scope.task("جاري الاسترجاع...") { m.restore(cid, data); Ui.ok("تم استرجاع النسخة ✅"); r++ }
        }) { Text("استرجاع", color = C.Red) } }, dismissButton = { TextButton({ pending = null }) { Text("إلغاء", color = C.Text2) } })
    }
}

// ==================== SETTINGS ====================
@Composable
fun SellerSettingsPage(m: SellerModel) {
    val scope = rememberScope()
    var a by remember { mutableStateOf("") }; var b by remember { mutableStateOf("") }
    Page {
        BCard {
            SectionTitle("🔐 تغيير رمز الدخول")
            Field(a, { v -> a = v.filter { it.isDigit() }.take(6) }, "الرمز الجديد (4-6 أرقام)", number = true, password = true)
            Field(b, { v -> b = v.filter { it.isDigit() }.take(6) }, "تأكيد الرمز", number = true, password = true)
            Btn("💾 حفظ") {
                if (a.length < 4) { Ui.err("الرمز يجب أن يكون 4 أرقام على الأقل"); return@Btn }
                if (a != b) { Ui.err("الرمزان غير متطابقان"); return@Btn }
                scope.task(onError = { Ui.err("خطأ") }) { m.ref("auth/pin").put(a); Ui.ok("تم تغيير الرمز بنجاح"); a = ""; b = "" }
            }
        }
        BCard {
            SectionTitle("ℹ️ عن النظام")
            Hint("كل شركة لها مشروع Firebase خاص بها، وبياناتها محفوظة أولاً بأول على موبايل المدير، ونسخة يومية مشفّرة على موبايلك.", C.Text, 13)
        }
    }
}
