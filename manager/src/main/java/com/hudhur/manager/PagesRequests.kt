package com.hudhur.manager

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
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
import com.hudhur.core.data.add
import com.hudhur.core.data.asNode
import com.hudhur.core.data.b
import com.hudhur.core.data.children
import com.hudhur.core.data.d
import com.hudhur.core.data.del
import com.hudhur.core.data.has
import com.hudhur.core.data.l
import com.hudhur.core.data.list
import com.hudhur.core.data.node
import com.hudhur.core.data.patch
import com.hudhur.core.data.put
import com.hudhur.core.data.s
import com.hudhur.core.logic.EXCUSE_TYPES_MGR
import com.hudhur.core.logic.LEAVE_MGR
import com.hudhur.core.logic.T
import com.hudhur.core.ui.BCard
import com.hudhur.core.ui.Badge
import com.hudhur.core.ui.Btn
import com.hudhur.core.ui.C
import com.hudhur.core.ui.Confirm
import com.hudhur.core.ui.DateField
import com.hudhur.core.ui.Empty
import com.hudhur.core.ui.Field
import com.hudhur.core.ui.GhostBtn
import com.hudhur.core.ui.Hint
import com.hudhur.core.ui.Page
import com.hudhur.core.ui.Row2
import com.hudhur.core.ui.SectionTitle
import com.hudhur.core.ui.Select
import com.hudhur.core.ui.Spinner
import com.hudhur.core.ui.TimeField
import com.hudhur.core.ui.Ui
import com.hudhur.core.ui.liveValue
import com.hudhur.core.ui.rememberScope
import com.hudhur.core.ui.task

@Composable
fun StatusBadge(st: String, ok: String, no: String, wait: String) =
    Badge(when (st) { "approved" -> ok; "rejected" -> no; else -> wait }, when (st) { "approved" -> C.Green; "rejected" -> C.Red; else -> C.Gold })

// ── excuses ─────────────────────────────────────────────────────────────
@Composable
fun ExcusesPage(m: MgrModel) {
    val scope = rememberScope()
    val raw = liveValue("excuses") { m.ref("excuses") }
    Page {
        if (raw == null) { Spinner(); return@Page }
        val items = raw.asNode().children().sortedByDescending { it.second.l("createdAt") }
        if (items.isEmpty()) Empty("📭", "لا توجد أعذار")
        items.forEach { (key, ex) ->
            BCard {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Text(ex.s("empName"), fontWeight = FontWeight.Bold)
                        Hint("${ex.s("warehouseName")} | ${ex.s("date")}")
                        Text(EXCUSE_TYPES_MGR[ex.s("type")] ?: ex.s("type"), fontSize = 13.sp)
                        Text(ex.s("reason"), fontSize = 13.sp, color = C.Text2)
                    }
                    StatusBadge(ex.s("status"), "✅ مقبول", "❌ مرفوض", "⏳ معلّق")
                }
                if (ex.s("status") == "pending") Row2 {
                    val eid = ex.s("empId")
                    Btn("✅ قبول", Modifier.weight(1f), C.Green, small = true) {
                        scope.task {
                            m.ref("excuses/$key").patch(mapOf("status" to "approved"))
                            m.ref("today/$eid").patch(mapOf("status" to "excused", "excuseCheckout" to true, "dateKey" to T.dateStr()))
                            m.notifyEmp(eid, "excuse_res", "✅ تم قبول عذرك"); Ui.ok("تم قبول العذر")
                        }
                    }
                    Btn("❌ رفض", Modifier.weight(1f), C.Red, small = true) {
                        scope.task {
                            m.ref("excuses/$key").patch(mapOf("status" to "rejected"))
                            m.ref("today/$eid").patch(mapOf("excuseCheckout" to false, "dateKey" to T.dateStr()))
                            m.notifyEmp(eid, "excuse_res", "❌ تم رفض عذرك"); Ui.toast("تم رفض العذر")
                        }
                    }
                }
            }
        }
    }
}

// ── leaves + missions ───────────────────────────────────────────────────
@Composable
fun LeavesPage(m: MgrModel, reload: Int) {
    val scope = rememberScope()
    var tab by remember { mutableStateOf("leaves") }
    val raw = liveValue("leaves") { m.ref("leaves") }
    Page {
        com.hudhur.core.ui.Chips(listOf("leaves" to "🌴 الإجازات", "missions" to "📋 المهام (الزمنيات)"), tab) { tab = it }
        if (tab == "missions") { MissionsSection(m, reload); return@Page }
        if (raw == null) { Spinner(); return@Page }
        val items = raw.asNode().children().sortedByDescending { it.second.l("createdAt") }
        if (items.isEmpty()) Empty("🌴", "لا توجد طلبات إجازة")
        items.forEach { (key, lv) ->
            val partial = lv.s("leaveType") == "partial"
            BCard {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Text(lv.s("empName"), fontWeight = FontWeight.Bold)
                        Hint(lv.s("warehouseName"))
                        Text("📅 " + lv.s("date"), color = C.Gold, fontSize = 13.sp)
                        if (partial && lv.has("fromTime")) Text("⏰ من ${lv.s("fromTime")} إلى ${lv.s("toTime")}", color = C.Blue, fontSize = 13.sp)
                        if (lv.has("leaveType")) Badge(LEAVE_MGR[lv.s("leaveType")] ?: lv.s("leaveType"), if (partial) C.Blue else C.Orange)
                        Text(lv.s("reason"), fontSize = 13.sp, color = C.Text2)
                    }
                    StatusBadge(lv.s("status"), "✅ مقبولة", "❌ مرفوضة", "⏳ معلّقة")
                }
                if (lv.s("status") == "pending") Row2 {
                    val eid = lv.s("empId"); val date = lv.s("date")
                    Btn("✅ قبول", Modifier.weight(1f), C.Green, small = true) {
                        scope.task {
                            m.ref("leaves/$key").patch(mapOf("status" to "approved"))
                            if (!partial) m.ref("today/$eid").patch(mapOf("status" to "leave", "leaveDate" to date))
                            else m.ref("todayPartialLeave/$eid").put(mapOf("status" to "approved", "date" to date, "fromTime" to lv.s("fromTime"), "toTime" to lv.s("toTime"), "leaveKey" to key, "approvedAt" to System.currentTimeMillis()))
                            m.notifyEmp(eid, "leave_res", (if (partial) "⏱ تمت الموافقة على إجازتك الزمنية في " else "🌴 تمت الموافقة على إجازتك في ") + date)
                            Ui.ok("تمت الموافقة على الإجازة")
                        }
                    }
                    Btn("❌ رفض", Modifier.weight(1f), C.Red, small = true) {
                        scope.task {
                            m.ref("leaves/$key").patch(mapOf("status" to "rejected"))
                            runCatching { m.ref("todayPartialLeave/$eid").del() }
                            m.notifyEmp(eid, "leave_res", "❌ تم رفض طلب إجازتك"); Ui.toast("تم رفض الإجازة")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MissionsSection(m: MgrModel, reload: Int) {
    val scope = rememberScope()
    var empF by remember { mutableStateOf("all") }
    var stF by remember { mutableStateOf("all") }
    var dateF by remember { mutableStateOf("") }
    var r by remember { mutableIntStateOf(0) }
    var items by remember { mutableStateOf<List<Pair<String, Node>>?>(null) }
    var edit by remember { mutableStateOf<String?>(null) } // "" = new
    var del by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(reload, r) {
        items = runCatching { m.ref("missions").node().children().sortedByDescending { it.second.s("assignedAt").ifBlank { it.second.s("date") } } }.getOrElse { Ui.err("خطأ في التحميل"); emptyList() }
    }
    Btn("➕ إسناد مهمة") { edit = "" }
    Row2 {
        Select("الموظف", listOf("all" to "كل الموظفين") + m.approved.map { it.key to it.value.s("name") }, empF, { empF = it }, Modifier.weight(1f))
        Select("الحالة", listOf("all" to "الكل", "assigned" to "🔔 مُسندة", "started" to "⚡ جارية", "completed" to "✅ مكتملة"), stF, { stF = it }, Modifier.weight(1f))
    }
    Row2 { DateField("التاريخ", dateF, { dateF = it }, Modifier.weight(1f)); if (dateF.isNotBlank()) GhostBtn("✕ مسح") { dateF = "" } }
    val l = items?.filter { (_, mi) -> (empF == "all" || mi.s("empId") == empF) && (stF == "all" || mi.s("status") == stF) && (dateF.isBlank() || mi.s("date") == dateF) }
    when {
        l == null -> Spinner()
        l.isEmpty() -> Empty("📋", "لا توجد مهام")
        else -> l.forEach { (key, mi) ->
            val st = mi.s("status").ifBlank { "assigned" }
            BCard {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Text(mi.s("empName").ifBlank { "--" }, fontWeight = FontWeight.Bold)
                        Text("📍 " + mi.s("location"), color = C.Gold, fontSize = 13.sp)
                        if (mi.has("description")) Hint(mi.s("description"))
                    }
                    Badge(mapOf("assigned" to "🔔 مُسندة", "started" to "⚡ جارية", "completed" to "✅ مكتملة")[st] ?: st, when (st) { "started" -> C.Orange; "completed" -> C.Green; else -> C.Gold })
                }
                Hint("📅 ${mi.s("date")}" + (if (mi.has("expectedTime")) "   🕐 ${mi.s("expectedTime")}" else "") +
                    (if (mi.has("startedAt")) "   بدأت: ${T.f12(mi.s("startedAt"))}" else "") + (if (mi.has("completedAt")) " • انتهت: ${T.f12(mi.s("completedAt"))}" else ""))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Btn("✏️ تعديل", Modifier.weight(1f), C.Blue, small = true) { edit = key }
                    Btn("🗑 حذف", Modifier.weight(1f), C.Red, small = true) { del = key }
                    if (st != "completed") Btn("✅ إتمام", Modifier.weight(1f), C.Green, small = true) {
                        scope.task {
                            m.ref("missions/$key").patch(mapOf("status" to "completed", "completedAt" to T.iso()))
                            if (mi.has("empId")) m.notifyEmp(mi.s("empId"), "mission", "✅ تم تسجيل إتمام المهمة من قِبل المدير")
                            Ui.ok("تم تسجيل إتمام المهمة"); r++
                        }
                    }
                }
            }
        }
    }
    edit?.let { k -> MissionDialog(m, k.ifBlank { null }, items?.firstOrNull { it.first == k }?.second) { edit = null; r++ } }
    del?.let { k -> Confirm("حذف المهمة", "هل تريد حذف هذه المهمة؟", "حذف", onOk = { scope.task { m.ref("missions/$k").del(); Ui.ok("تم حذف المهمة"); r++ } }) { del = null } }
}


@Composable
fun MissionDialog(m: MgrModel, key: String?, cur: Node?, onClose: () -> Unit) {
    val scope = rememberScope()
    var emp by remember { mutableStateOf(cur?.s("empId").orEmpty()) }
    var loc by remember { mutableStateOf(cur?.s("location").orEmpty()) }
    var desc by remember { mutableStateOf(cur?.s("description").orEmpty()) }
    var date by remember { mutableStateOf(cur?.s("date") ?: T.dateStr()) }
    var time by remember { mutableStateOf(cur?.s("expectedTime").orEmpty()) }
    AlertDialog(onDismissRequest = onClose, containerColor = C.Card, title = { Text(if (key != null) "✏️ تعديل مهمة" else "📋 إضافة مهمة", fontWeight = FontWeight.Black) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Select("الموظف", listOf("" to "اختر موظفاً...") + m.approved.map { it.key to it.value.s("name") }, emp, { emp = it })
            Field(loc, { loc = it }, "موقع / عنوان المهمة")
            Field(desc, { desc = it }, "الوصف", lines = 2)
            DateField("التاريخ", date, { date = it })
            TimeField("الوقت المتوقع", time, { time = it }, Modifier.fillMaxWidth())
        }
    }, confirmButton = {
        TextButton(onClick = {
            if (emp.isBlank()) { Ui.err("اختر موظفاً"); return@TextButton }
            if (loc.isBlank()) { Ui.err("أدخل موقع / عنوان المهمة"); return@TextButton }
            if (date.isBlank()) { Ui.err("اختر التاريخ"); return@TextButton }
            scope.task {
                val data = mutableMapOf<String, Any?>("empId" to emp, "empName" to m.empName(emp), "location" to loc.trim(), "description" to desc.trim(), "date" to date, "expectedTime" to time)
                if (key != null) { m.ref("missions/$key").patch(data); Ui.ok("تم تعديل المهمة ✅") }
                else {
                    data["status"] = "assigned"; data["assignedAt"] = T.iso()
                    m.ref("missions").add(data)
                    m.notifyEmp(emp, "mission", "📋 مهمة جديدة: ${loc.trim()} — بتاريخ $date")
                    Ui.ok("تم إسناد المهمة ✅")
                }
                onClose()
            }
        }) { Text("💾 حفظ", color = C.Gold, fontWeight = FontWeight.Bold) }
    }, dismissButton = { TextButton(onClick = onClose) { Text("إلغاء") } })
}

// ── location review ─────────────────────────────────────────────────────
@Composable
fun LocReviewPage(m: MgrModel, reload: Int) {
    val scope = rememberScope()
    val ctx = LocalContext.current
    var r by remember { mutableIntStateOf(0) }
    var items by remember { mutableStateOf<List<Pair<String, Node>>?>(null) }
    LaunchedEffect(reload, r) { items = runCatching { m.ref("records").orderByChild("locStatus").equalTo("pending").list().sortedByDescending { it.second.s("timestamp") } }.getOrElse { Ui.err("خطأ في التحميل"); emptyList() } }
    Page {
        val l = items
        when {
            l == null -> Spinner()
            l.isEmpty() -> Empty("✅", "لا توجد مواقع معلّقة")
            else -> l.forEach { (key, rec) ->
                BCard {
                    Row(verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1f)) {
                            Text(rec.s("empName"), fontWeight = FontWeight.Bold)
                            Hint(T.dateTime(rec.s("timestamp")) + " · " + (if (rec.s("type") == "in") "حضور" else if (rec.s("type") == "out") "انصراف" else rec.s("type")))
                            Text(rec.s("locationName").ifBlank { "غير محدد" }, fontSize = 13.sp)
                        }
                        Badge("⏳ معلّق", C.Gold)
                    }
                    if (rec.d("lat") != null) TextButton(onClick = {
                        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps?q=${rec.d("lat")},${rec.d("lng")}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }) { Text("🗺 فتح الخريطة", color = C.Blue) }
                    Row2 {
                        Btn("✅ قبول", Modifier.weight(1f), C.Green, small = true) { scope.task { m.ref("records/$key").patch(mapOf("locStatus" to "approved")); Ui.ok("تم قبول الموقع"); r++ } }
                        Btn("❌ رفض", Modifier.weight(1f), C.Red, small = true) {
                            scope.task {
                                val eid = rec.s("empId"); val type = rec.s("type")
                                m.ref("records/$key").patch(mapOf("locStatus" to "rejected"))
                                if (type == "in") m.ref("today/$eid/checkIn").del()
                                if (type == "out") m.ref("today/$eid/checkOut").del()
                                m.notifyEmp(eid, "loc_rejected", "📍 تم رفض موقعك لتسجيل ${if (type == "in") "الحضور" else "الانصراف"}")
                                Ui.toast("تم رفض الموقع"); r++
                            }
                        }
                    }
                }
            }
        }
    }
}

// ── private messages ────────────────────────────────────────────────────
@Composable
fun MessagesPage(m: MgrModel, reload: Int) {
    val scope = rememberScope()
    var emp by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var r by remember { mutableIntStateOf(0) }
    var items by remember { mutableStateOf<List<Node>?>(null) }
    LaunchedEffect(reload, r) {
        runCatching { m.loadEmployees() }
        items = runCatching { m.ref("private_messages").node().children().map { it.second }.sortedByDescending { it.l("createdAt") } }.getOrElse { emptyList() }
    }
    Page {
        BCard {
            SectionTitle("💬 رسالة خاصة جديدة")
            Select("الموظف", listOf("" to "اختر موظفاً...") + m.approved.map { it.key to it.value.s("name") }, emp, { emp = it })
            Field(body, { body = it }, "نص الرسالة", lines = 3)
            Btn("📤 إرسال") {
                if (emp.isBlank()) { Ui.err("اختر موظفاً"); return@Btn }
                if (body.isBlank()) { Ui.err("اكتب نص الرسالة"); return@Btn }
                scope.task {
                    val n = m.empName(emp)
                    m.notifyEmp(emp, "private_msg", body.trim())
                    m.ref("private_messages").add(mapOf("empId" to emp, "empName" to n, "message" to body.trim(), "createdAt" to System.currentTimeMillis(), "read" to false))
                    Ui.ok("تم إرسال الرسالة لـ $n"); body = ""; r++
                }
            }
        }
        SectionTitle("الرسائل المرسلة")
        val l = items
        when {
            l == null -> Spinner()
            l.isEmpty() -> Empty("💬", "لا توجد رسائل")
            else -> l.forEach { msg ->
                BCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(m.employees[msg.s("empId")]?.s("name") ?: msg.s("empName").ifBlank { "موظف" }, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                        Hint(T.dateMs(msg.l("createdAt")))
                    }
                    Text(msg.s("message"), fontSize = 14.sp)
                }
            }
        }
    }
}

// ── admin notifications ─────────────────────────────────────────────────
@Composable
fun AdminNotifsPage(m: MgrModel, raw: Any?) {
    val scope = rememberScope()
    var ask by remember { mutableStateOf(false) }
    val items = raw.asNode().children().sortedByDescending { it.second.s("timestamp") }
    LaunchedEffect(raw) {
        val up = items.filter { it.second.b("read") != true }.associate { it.first + "/read" to true }
        if (up.isNotEmpty()) runCatching { m.ref("notifications/admin").patch(up) }
    }
    val icon = mapOf("checkin" to "⏰", "checkout" to "🚪", "excuse_new" to "📝", "leave_new" to "🌴", "reg_new" to "👤", "new_reg" to "👤", "mission" to "📋", "mission_start" to "📋", "mission_end" to "📋")
    val label = mapOf("checkin" to "تسجيل حضور", "checkout" to "تسجيل انصراف", "excuse_new" to "عذر جديد", "leave_new" to "طلب إجازة", "reg_new" to "طلب تسجيل", "new_reg" to "طلب تسجيل", "mission" to "تحديث مهمة", "mission_start" to "تحديث مهمة", "mission_end" to "تحديث مهمة")
    Page {
        if (items.isNotEmpty()) GhostBtn("🗑 مسح جميع الإشعارات", color = C.Red) { ask = true }
        when {
            raw == null -> Spinner()
            items.isEmpty() -> Empty("🔕", "لا توجد إشعارات")
            else -> items.forEach { (_, n) ->
                BCard(border = if (n.b("read") == true) C.Border else C.Gold) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${icon[n.s("type")] ?: "🔔"} ${label[n.s("type")] ?: ""}", Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Hint(T.dateTime(n.s("timestamp")))
                    }
                    Text(n.s("message"), fontSize = 14.sp)
                }
            }
        }
    }
    if (ask) Confirm("مسح الإشعارات", "هل تريد حذف جميع الإشعارات؟", "حذف", onOk = { scope.task { m.ref("notifications/admin").del(); Ui.ok("تم مسح الإشعارات") } }) { ask = false }
}
