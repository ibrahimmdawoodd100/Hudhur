package com.hudhur.manager

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hudhur.core.data.Node
import com.hudhur.core.data.asNode
import com.hudhur.core.data.b
import com.hudhur.core.data.children
import com.hudhur.core.data.d
import com.hudhur.core.data.del
import com.hudhur.core.data.has
import com.hudhur.core.data.l
import com.hudhur.core.data.list
import com.hudhur.core.data.n
import com.hudhur.core.data.node
import com.hudhur.core.data.patch
import com.hudhur.core.data.read
import com.hudhur.core.data.s
import com.hudhur.core.logic.Holidays
import com.hudhur.core.logic.T
import com.hudhur.core.logic.byEmpDate
import com.hudhur.core.logic.dayStatus
import com.hudhur.core.logic.forToday
import com.hudhur.core.ui.BCard
import com.hudhur.core.ui.Badge
import com.hudhur.core.ui.Btn
import com.hudhur.core.ui.C
import com.hudhur.core.ui.Chips
import com.hudhur.core.ui.Confirm
import com.hudhur.core.ui.CopyRow
import com.hudhur.core.ui.DateField
import com.hudhur.core.ui.Empty
import com.hudhur.core.ui.Field
import com.hudhur.core.ui.Hint
import com.hudhur.core.ui.InfoRow
import com.hudhur.core.ui.Page
import com.hudhur.core.ui.Row2
import com.hudhur.core.ui.SectionTitle
import com.hudhur.core.ui.Select
import com.hudhur.core.ui.Spinner
import com.hudhur.core.ui.Stat
import com.hudhur.core.ui.Ui
import com.hudhur.core.ui.rememberScope
import com.hudhur.core.ui.task

fun whOptions(m: MgrModel, all: Boolean = true) = (if (all) listOf("all" to "كل الفروع") else emptyList()) + m.warehouses.map { it.key to it.value.s("name") }

/** One row of the dashboard / attendance tables. */
@Composable
fun EmpRow(name: String, sub: String, status: Pair<String, String>, inT: String, outT: String, extra: String? = null, extraColor: androidx.compose.ui.graphics.Color = C.Text2, onClick: (() -> Unit)? = null) {
    BCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(name, fontWeight = FontWeight.Bold); Hint(sub) }
            Badge(status.first, C.named(status.second))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Hint("حضور: $inT"); Hint("انصراف: $outT"); extra?.let { Hint(it, extraColor) }
        }
    }
}

// ── dashboard ───────────────────────────────────────────────────────────
@Composable
fun DashboardPage(m: MgrModel, reload: Int) {
    var wh by remember { mutableStateOf("all") }
    var data by remember { mutableStateOf<Triple<Node, Node, Node>?>(null) }
    var modal by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(reload) {
        runCatching { m.loadEmployees(); data = Triple(m.ref("today").node(), m.ref("leaves").node(), m.ref("excuses").node()) }
            .onFailure { Ui.err("خطأ في تحميل البيانات") }
    }
    Page {
        val d = data
        if (d == null) { Spinner(); return@Page }
        val today = T.dateStr()
        val leaveIds = d.second.children().filter { it.second.s("date") == today && it.second.s("status") == "approved" && it.second.b("isPartial") != true }.map { it.second.s("empId") }.toSet()
        val exc = byEmpDate(d.third)
        var present = 0; var absent = 0; var onLeave = 0
        val rows = m.approved.filter { wh == "all" || it.value.s("warehouseId") == wh }.map { (eid, emp) ->
            val td = d.first.n(eid).forToday(today)
            val st = dayStatus(td, eid in leaveIds, exc[eid]?.get(today))
            when (st.first) { "🌴 إجازة" -> onLeave++; "❌ غائب" -> absent++; else -> present++ }
            Triple(eid, emp, td to st)
        }
        Row2 {
            Stat("${m.approved.size}", "إجمالي الموظفين", C.Text, Modifier.weight(1f))
            Stat("$present", "حاضرون", C.Green, Modifier.weight(1f))
        }
        Row2 {
            Stat("$absent", "غائبون", C.Red, Modifier.weight(1f))
            Stat("$onLeave", "في إجازة", C.Purple, Modifier.weight(1f))
        }
        Chips(whOptions(m).map { if (it.first == "all") "all" to "الكل" else it }, wh) { wh = it }
        if (rows.isEmpty()) Empty("📭", "لا توجد بيانات")
        rows.forEach { (eid, emp, x) ->
            val (td, st) = x
            EmpRow(emp.s("name"), "${emp.s("role")} · ${emp.s("warehouseName")}", st, T.f12(td.s("checkIn")), T.f12(td.s("checkOut")), td.s("locationName").ifBlank { null }) { modal = eid }
        }
    }
    modal?.let { EmpModal(m, it) { modal = null } }
}

// ── attendance (with delay column) ──────────────────────────────────────
@Composable
fun AttendancePage(m: MgrModel, reload: Int) {
    var date by remember { mutableStateOf(T.dateStr()) }
    var wh by remember { mutableStateOf("all") }
    var stF by remember { mutableStateOf("all") }
    var rows by remember { mutableStateOf<List<Triple<Node, Pair<String, String>, Map<String, Any?>>>?>(null) }
    LaunchedEffect(date, wh, reload) {
        rows = null
        rows = runCatching {
            val settings = m.ref("settings").node()
            val todayStr = T.dateStr()
            val holiday = Holidays.isHoliday(date, settings)
            val exc = byEmpDate(m.ref("excuses").node())
            val leaves = m.ref("leaves").node().children().map { it.second }
            val att = HashMap<String, MutableMap<String, Any?>>()
            if (date == todayStr) {
                m.ref("today").node().children().forEach { (eid, td) ->
                    if (!td.has("dateKey") || td.s("dateKey") == todayStr) att[eid] = mutableMapOf("checkIn" to td["checkIn"], "checkOut" to td["checkOut"], "locationName" to td["locationName"], "delayMins" to td.l("delayMins"))
                }
            } else {
                m.ref("records").node().children().forEach { (_, r) ->
                    if (r.s("timestamp").isEmpty() || r.s("empId").isEmpty()) return@forEach
                    if (r.s("timestamp").substringBefore("T") != date) return@forEach
                    val a = att.getOrPut(r.s("empId")) { mutableMapOf() }
                    if (r.s("type") == "in" && a["checkIn"] == null) a["checkIn"] = r.s("timestamp")
                    if (r.s("type") == "out" && a["checkOut"] == null) a["checkOut"] = r.s("timestamp")
                    if (r.has("locationName")) a["locationName"] = r.s("locationName")
                    if (r.l("delayMins") > 0) a["delayMins"] = r.l("delayMins")
                }
            }
            m.approved.filter { wh == "all" || it.value.s("warehouseId") == wh }.mapNotNull { (eid, emp) ->
                val td: Node = att[eid] ?: emptyMap()
                val isLeave = leaves.any { it.s("empId") == eid && it.s("date") == date && it.s("status") == "approved" && it.b("isPartial") != true }
                Triple(emp, dayStatus(td, isLeave, exc[eid]?.get(date), holiday), td)
            }
        }.getOrElse { Ui.err("خطأ في التحميل"); emptyList() }
    }
    Page {
        Row2 {
            DateField("التاريخ", date, { date = it }, Modifier.weight(1f), max = T.dateStr())
            Select("الفرع", whOptions(m), wh, { wh = it }, Modifier.weight(1f))
        }
        Chips(listOf("all" to "الكل", "present" to "حاضر", "absent" to "غائب", "leave" to "إجازة"), stF) { stF = it }
        val r = rows
        when {
            r == null -> Spinner()
            r.isEmpty() -> Empty("📭", "لا توجد بيانات")
            else -> r.filter { (_, st, _) ->
                val smap = mapOf("present" to listOf("✅ حاضر", "🚪 انصرف", "🚪 انصرف (بعذر)", "📝 معذور"), "absent" to listOf("❌ غائب"), "leave" to listOf("🌴 إجازة"))
                stF == "all" || smap[stF]?.contains(st.first) == true
            }.forEach { (emp, st, td) ->
                val dm = (td["delayMins"] as? Number)?.toLong() ?: 0
                EmpRow(emp.s("name"), "${emp.s("role")} · ${emp.s("warehouseName")}", st, T.f12(td.s("checkIn")), T.f12(td.s("checkOut")),
                    if (dm > 0) "تأخير $dm د" else "تأخير —", if (dm > 0) C.Orange else C.Text2)
            }
        }
    }
}

// ── employees ───────────────────────────────────────────────────────────
@Composable
fun EmployeesPage(m: MgrModel, reload: Int) {
    val scope = rememberScope()
    var search by remember { mutableStateOf("") }
    var wh by remember { mutableStateOf("all") }
    var modal by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    var creds by remember { mutableStateOf<Triple<String, String, MgrModel.Creds>?>(null) }
    val bypass = com.hudhur.core.ui.liveValue("bypass") { m.ref("deviceBypassRequests") }
    LaunchedEffect(reload) { runCatching { m.loadEmployees() } }
    Page {
        // device approval requests (answerBypass)
        val pend = bypass.asNode().children().filter { it.second.s("status") == "pending" }
        if (pend.isNotEmpty()) {
            SectionTitle("📱 طلبات تسجيل جهاز جديد", C.Blue)
            pend.forEach { (eid, req) ->
                BCard {
                    Text(req.s("name").ifBlank { req.s("uid") }, fontWeight = FontWeight.Bold); Hint("يطلب تسجيل جهاز جديد")
                    Row2 {
                        Btn("✅ موافقة", Modifier.weight(1f), C.Green, small = true) { scope.task { m.ref("deviceBypassRequests/$eid/status").setValue("approved"); Ui.ok("تمت الموافقة — الموظف يسجّل الآن") } }
                        Btn("❌ رفض", Modifier.weight(1f), C.Red, small = true) { scope.task { m.ref("deviceBypassRequests/$eid/status").setValue("rejected"); Ui.err("تم رفض الطلب") } }
                    }
                }
            }
        }
        Btn(if (adding) "✕ إغلاق" else "➕ إضافة موظف", color = if (adding) C.Border else C.Gold) { adding = !adding }
        if (adding) AddEmployeePanel(m) { name, c -> adding = false; creds = Triple("✅ تم إضافة الموظف", "أعطِ هذه البيانات لـ $name ليسجّل دخوله بتطبيق الموظف:|$name", c) }
        // waiting for first activation
        val pa = m.employees.filter { it.value.s("status") == "pending_activation" }
        if (pa.isNotEmpty()) {
            SectionTitle("⏳ بانتظار التفعيل")
            pa.forEach { (eid, emp) ->
                BCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(emp.s("name"), fontWeight = FontWeight.Bold); Hint("${emp.s("empId")} • ${emp.s("role")}") }
                        Btn("🔑 بيانات دخول", Modifier.width(140.dp), C.Blue, small = true) {
                            scope.task("جاري إنشاء بيانات دخول جديدة...") { val c = m.createEmployeeAccount(eid, emp.s("name"), emp.s("empId")); creds = Triple("🔑 بيانات دخول جديدة", "بيانات دخول ${emp.s("name")}:|${emp.s("name")}", c) }
                        }
                    }
                }
            }
        }
        Field(search, { search = it }, "🔍 بحث بالاسم أو الرقم الوظيفي")
        Select("الفرع", whOptions(m), wh, { wh = it })
        val list = m.approved.filter { (_, e) ->
            (search.isBlank() || e.s("name").lowercase().contains(search.lowercase()) || e.s("empId").lowercase().contains(search.lowercase())) && (wh == "all" || e.s("warehouseId") == wh)
        }
        if (list.isEmpty()) Empty("👤", "لا يوجد موظفون")
        list.forEach { (eid, emp) ->
            BCard(onClick = { modal = eid }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(emp.s("name").take(1), fontSize = 22.sp, color = C.Gold, fontWeight = FontWeight.Black); Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) { Text(emp.s("name"), fontWeight = FontWeight.Bold); Hint(emp.s("empId")) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Badge(emp.s("role"), C.Blue); Badge(emp.s("warehouseName"), C.Purple) }
                Btn("🔑 بيانات دخول جديدة", Modifier.fillMaxWidth(), C.Surface, small = true) {
                    scope.task("جاري إنشاء بيانات دخول جديدة...") { val c = m.createEmployeeAccount(eid, emp.s("name"), emp.s("empId")); creds = Triple("🔑 بيانات دخول جديدة", "بيانات دخول ${emp.s("name")}:|${emp.s("name")}", c) }
                }
            }
        }
    }
    modal?.let { EmpModal(m, it, onCreds = { t, d, c -> creds = Triple(t, d, c) }) { modal = null } }
    creds?.let { (t, d, c) -> CredsDialog(t, d.substringBefore("|"), d.substringAfter("|"), c) { creds = null } }
}

@Composable
fun AddEmployeePanel(m: MgrModel, onDone: (String, MgrModel.Creds) -> Unit) {
    val scope = rememberScope()
    var name by remember { mutableStateOf("") }
    var empId by remember { mutableStateOf("") }
    var role by remember { mutableStateOf("") }
    var wh by remember { mutableStateOf("") }
    var salary by remember { mutableStateOf("") }
    var ded by remember { mutableStateOf("") }
    BCard(border = C.Gold) {
        SectionTitle("👤 موظف جديد")
        Field(name, { name = it }, "الاسم الكامل")
        Field(empId, { empId = it }, "الرقم الوظيفي")
        Field(role, { role = it }, "المسمى الوظيفي")
        Select("الفرع", listOf("" to "اختر الفرع...") + whOptions(m, false), wh, { wh = it })
        Row2 {
            Field(salary, { salary = it }, "الراتب الشهري", Modifier.weight(1f), number = true)
            Field(ded, { ded = it }, "استقطاع الغياب %", Modifier.weight(1f), number = true, placeholder = "100")
        }
        Btn("✅ إضافة وإنشاء بيانات الدخول") {
            scope.task("جاري إضافة الموظف...") {
                val c = m.addEmployee(name.trim(), empId.trim(), role.trim(), wh, salary.toDoubleOrNull() ?: 0.0, if (ded.isBlank()) 100.0 else ded.toDoubleOrNull() ?: 100.0)
                onDone(name.trim(), c)
            }
        }
    }
}

/** showActLinkModal(): credentials + WhatsApp share. */
@Composable
fun CredsDialog(title: String, desc: String, empName: String, c: MgrModel.Creds, onClose: () -> Unit) {
    val ctx = LocalContext.current
    AlertDialog(onDismissRequest = {}, containerColor = C.Card, title = { Text(title, fontWeight = FontWeight.Black) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(desc, color = C.Text2)
            CopyRow("👤 اسم المستخدم", c.username)
            CopyRow("🔑 الرقم السري", c.password)
            Hint("⚠️ احفظ هذه البيانات الآن — لن يظهر الرقم السري مرة أخرى", C.Orange)
            Btn("📲 إرسال عبر واتساب", color = C.Green) {
                val msg = "مرحباً $empName،\nبيانات دخولك بتطبيق الموظف:\n\n👤 اسم المستخدم: ${c.username}\n🔑 الرقم السري: ${c.password}\n\nحمّل تطبيق \"بصمة الموظف\" وسجّل دخولك بهذه البيانات، ثم سجّل بصمتك لتفعيل حسابك."
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/?text=" + Uri.encode(msg))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }
    }, confirmButton = { TextButton(onClick = onClose) { Text("تم") } })
}

@Composable
fun EmpModal(m: MgrModel, eid: String, onCreds: (String, String, MgrModel.Creds) -> Unit = { _, _, _ -> }, onClose: () -> Unit) {
    val scope = rememberScope()
    val ctx = LocalContext.current
    val emp = m.employees[eid] ?: run { onClose(); return }
    var td by remember { mutableStateOf<Node>(emptyMap()) }
    LaunchedEffect(eid) { td = runCatching { m.ref("today/$eid").node() }.getOrElse { emptyMap() } }
    var newWh by remember { mutableStateOf(emp.s("warehouseId")) }
    var salary by remember { mutableStateOf(emp.d("salary")?.let { if (it % 1 == 0.0) it.toLong().toString() else it.toString() } ?: "0") }
    var ded by remember { mutableStateOf(emp.d("deductionPercent")?.let { if (it % 1 == 0.0) it.toLong().toString() else it.toString() } ?: "100") }
    var confirm by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = onClose, containerColor = C.Card, title = { Text("👤 " + emp.s("name"), fontWeight = FontWeight.Black) }, text = {
        Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle("معلومات الموظف")
            InfoRow("الاسم", emp.s("name")); InfoRow("الرقم الوظيفي", emp.s("empId").ifBlank { "--" }); InfoRow("المسمى", emp.s("role").ifBlank { "--" })
            InfoRow("الحالة", if (emp.s("status") == "approved") "✅ معتمد" else emp.s("status"))
            val sc = emp.n("schedule")
            if (sc.isNotEmpty()) {
                SectionTitle("🗓 جدوله الخاص")
                InfoRow("نافذة الحضور", "${sc.n("checkIn").s("from").ifBlank { "--" }} ← ${sc.n("checkIn").s("to").ifBlank { "--" }}")
                InfoRow("نافذة الانصراف", "${sc.n("checkOut").s("from").ifBlank { "--" }} ← ${sc.n("checkOut").s("to").ifBlank { "--" }}")
            }
            SectionTitle("🏢 نقل الفرع")
            InfoRow("الفرع الحالي", emp.s("warehouseName").ifBlank { "--" })
            Select("نقل الموظف إلى فرع آخر", whOptions(m, false), newWh, { newWh = it })
            Btn("🔄 نقل الفرع الآن", color = C.Purple, small = true) {
                if (newWh == emp.s("warehouseId")) Ui.toast("الموظف أصلاً بهذا الفرع") else confirm = "transfer"
            }
            SectionTitle("💰 الراتب")
            Field(salary, { salary = it }, "الراتب الأساسي (شهري)", number = true)
            Field(ded, { ded = it }, "نسبة الاستقطاع لكل يوم غياب %", number = true)
            Btn("💾 حفظ بيانات الراتب", color = C.Blue, small = true) {
                scope.task { m.ref("employees/$eid").patch(mapOf("salary" to (salary.toDoubleOrNull() ?: 0.0), "deductionPercent" to (ded.toDoubleOrNull() ?: 0.0))); m.loadEmployees(); Ui.ok("تم حفظ بيانات الراتب") }
            }
            SectionTitle("سجل اليوم")
            val t = td.forToday(T.dateStr())
            InfoRow("وقت الحضور", T.f12(t.s("checkIn"))); InfoRow("وقت الانصراف", T.f12(t.s("checkOut")))
            InfoRow("التأخير", if (t.l("delayMins") > 0) "${t.l("delayMins")} دقيقة" else "لا يوجد", C.Orange)
            InfoRow("الموقع", t.s("locationName").ifBlank { "غير محدد" })
            if (t.d("lat") != null && t.d("lng") != null) TextButton(onClick = {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps?q=${t.d("lat")},${t.d("lng")}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }) { Text("🗺 فتح الخريطة", color = C.Blue) }
            Row2 {
                Btn("✅ تعديل → حاضر", Modifier.weight(1f), C.Green, small = true) {
                    scope.task {
                        // overrideAttendance('present')
                        m.ref("today/$eid").patch(mapOf("checkIn" to T.iso(), "dateKey" to T.dateStr(), "empId" to eid, "empName" to emp.s("name")))
                        Ui.ok("تم التعديل بنجاح"); onClose()
                    }
                }
                Btn("❌ تسجيل غياب", Modifier.weight(1f), C.Red, small = true) { scope.task { m.ref("today/$eid").del(); Ui.ok("تم التعديل بنجاح"); onClose() } }
            }
            Row2 {
                Btn("🔑 إعادة البصمة", Modifier.weight(1f), C.Blue, small = true) { confirm = "bio" }
                Btn("🗑 حذف", Modifier.weight(1f), C.Border, small = true) { confirm = "delete" }
            }
        }
    }, confirmButton = { TextButton(onClick = onClose) { Text("إغلاق") } })
    when (confirm) {
        "transfer" -> Confirm("🔄 نقل الفرع", "هل تريد نقل \"${emp.s("name")}\" من \"${emp.s("warehouseName").ifBlank { "--" }}\" إلى \"${m.warehouses[newWh]?.s("name")}\"؟", onOk = {
            scope.task("جاري نقل الموظف...") {
                val n = m.warehouses[newWh]?.s("name").orEmpty()
                m.ref("employees/$eid").patch(mapOf("warehouseId" to newWh, "warehouseName" to n)); m.loadEmployees()
                Ui.ok("تم نقل \"${emp.s("name")}\" إلى $n"); onClose()
            }
        }) { confirm = null }
        "bio" -> Confirm("🔑 إعادة تعيين البصمة", "هل تريد إعادة تعيين بصمة \"${emp.s("name")}\"؟\nسيحتاج الموظف لبيانات دخول جديدة لتفعيل الجهاز من جديد.", onOk = {
            scope.task("جاري إعادة التعيين...") { val c = m.resetBio(eid); onClose(); onCreds("🔑 تم إعادة التعيين", "بيانات دخول جديدة لـ ${emp.s("name")}:|${emp.s("name")}", c) }
        }) { confirm = null }
        "delete" -> Confirm("حذف الموظف", "هل أنت متأكد من حذف الموظف \"${emp.s("name")}\"؟ سيتم حذف جميع بياناته.", "حذف", onOk = {
            onClose()
            scope.task("جاري الحذف...") { m.deleteEmployee(eid) { Ui.showLoading(it) }; Ui.ok("تم حذف الموظف بنجاح") }
        }) { confirm = null }
    }
}

// ── registration approvals (loadApprovals — old self-registered accounts) ──
@Composable
fun ApprovalsPage(m: MgrModel, reload: Int) {
    val scope = rememberScope()
    var items by remember { mutableStateOf<List<Pair<String, Node>>?>(null) }
    var r by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload, r) { items = runCatching { m.ref("employees").orderByChild("status").equalTo("pending").list() }.getOrElse { emptyList() } }
    Page {
        val l = items
        when {
            l == null -> Spinner()
            l.isEmpty() -> Empty("✅", "لا توجد طلبات")
            else -> l.forEach { (key, emp) ->
                BCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(emp.s("name"), fontWeight = FontWeight.Bold); Hint("${emp.s("empId")} | ${emp.s("role")}") }
                        Badge("⏳ معلّق", C.Gold)
                    }
                    Row2 {
                        Btn("✅ موافقة", Modifier.weight(1f), C.Green, small = true) {
                            scope.task { m.ref("employees/$key").patch(mapOf("status" to "approved")); m.notifyEmp(key, "approved", "✅ تمت الموافقة على طلب تسجيلك"); Ui.ok("تمت الموافقة على " + emp.s("name")); m.loadEmployees(); r++ }
                        }
                        Btn("❌ رفض", Modifier.weight(1f), C.Red, small = true) {
                            scope.task { m.ref("employees/$key").patch(mapOf("status" to "rejected")); m.notifyEmp(key, "rejected", "❌ تم رفض طلب تسجيلك"); Ui.toast("تم رفض " + emp.s("name")); m.loadEmployees(); r++ }
                        }
                    }
                }
            }
        }
    }
}
