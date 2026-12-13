package com.hudhur.manager

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.hudhur.core.data.Node
import com.hudhur.core.data.add
import com.hudhur.core.data.asNode
import com.hudhur.core.data.b
import com.hudhur.core.data.children
import com.hudhur.core.data.d
import com.hudhur.core.data.del
import com.hudhur.core.data.n
import com.hudhur.core.data.node
import com.hudhur.core.data.patch
import com.hudhur.core.data.put
import com.hudhur.core.data.s
import com.hudhur.core.logic.T
import com.hudhur.core.ui.BCard
import com.hudhur.core.ui.Btn
import com.hudhur.core.ui.C
import com.hudhur.core.ui.Confirm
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
import com.hudhur.core.ui.rememberScope
import com.hudhur.core.ui.task

/** Full-screen sheet used for the map / schedule modals. */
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

fun radiusText(r: Double) = if (r >= 1000) "%.1f كم".format(r / 1000) else "${r.toLong()} متر"

// ==================== WAREHOUSES ====================
@Composable
fun WarehousesPage(act: MainActivity, m: MgrModel, reload: Int) {
    val scope = rememberScope()
    var r by remember { mutableIntStateOf(0) }
    var loaded by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var edit by remember { mutableStateOf<Pair<String, String>?>(null) }
    var del by remember { mutableStateOf<String?>(null) }
    var sched by remember { mutableStateOf<Pair<String, String>?>(null) }
    var geo by remember { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(reload, r) {
        runCatching { m.warehouses = m.ref("warehouses").node().children().toMap(); m.loadEmployees() }
        loaded = true
    }
    Page {
        BCard {
            SectionTitle("🏭 إضافة فرع")
            Row2 {
                Field(newName, { newName = it }, "اسم الفرع الجديد", Modifier.weight(1f))
                Btn("+ إضافة", Modifier.width(100.dp)) {
                    val n = newName.trim()
                    if (n.isEmpty()) { Ui.err("أدخل اسم الفرع"); return@Btn }
                    scope.task { m.ref("warehouses").add(mapOf("name" to n, "active" to true)); Ui.ok("تم إضافة الفرع"); newName = ""; r++ }
                }
            }
        }
        when {
            !loaded -> Spinner()
            m.warehouses.isEmpty() -> Empty("🏭", "لا توجد فروع")
            else -> m.warehouses.forEach { (id, wh) ->
                val cnt = m.employees.values.count { it.s("warehouseId") == id && it.s("status") == "approved" }
                val gz = wh.n("geoZone"); val sc = wh.n("schedule")
                BCard {
                    Text("🏭 " + wh.s("name"), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Hint("$cnt موظف")
                    if (gz.d("lat") != null) Hint("📍 موقع محدد (${(gz.d("radius") ?: 300.0).toLong()}م)", C.Green, 11) else Hint("📍 لا يوجد موقع", size = 11)
                    if (sc.isNotEmpty()) Hint("⏰ ${sc.n("checkIn").s("from").ifBlank { "--" }} – ${sc.n("checkOut").s("to").ifBlank { "--" }}", C.Gold, 11) else Hint("⏰ لا يوجد دوام خاص", size = 11)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Btn("⏰", Modifier.weight(1f), C.Gold, small = true) { sched = id to wh.s("name") }
                        Btn("📍", Modifier.weight(1f), C.Green, small = true) { geo = id to wh.s("name") }
                        Btn("✏️", Modifier.weight(1f), C.Surface, small = true) { edit = id to wh.s("name") }
                        Btn("🗑", Modifier.weight(1f), C.Red, small = true) { del = id }
                    }
                }
            }
        }
    }
    edit?.let { (id, old) ->
        var name by remember(id) { mutableStateOf(old) }
        AlertDialog(onDismissRequest = { edit = null }, containerColor = C.Card, title = { Text("اسم الفرع:") },
            text = { Field(name, { name = it }, "اسم الفرع") },
            confirmButton = { TextButton({
                if (name.isBlank()) return@TextButton
                edit = null
                scope.task(onError = { Ui.err("خطأ") }) { m.ref("warehouses/$id").patch(mapOf("name" to name.trim())); Ui.ok("تم التعديل"); r++ }
            }) { Text("حفظ", color = C.Gold) } },
            dismissButton = { TextButton({ edit = null }) { Text("إلغاء", color = C.Text2) } })
    }
    del?.let { id ->
        Confirm("حذف الفرع", "هل تريد حذف هذا الفرع؟", onOk = {
            del = null
            scope.task { m.ref("warehouses/$id").del(); Ui.ok("تم الحذف"); r++ }
        }, onDismiss = { del = null })
    }
    sched?.let { (id, name) -> WhScheduleSheet(m, id, name, { sched = null }) { sched = null; r++ } }
    geo?.let { (id, name) -> WhGeoSheet(act, m, id, name, { geo = null }) { geo = null; r++ } }
}

@Composable
private fun WhScheduleSheet(m: MgrModel, id: String, name: String, onClose: () -> Unit, onSaved: () -> Unit) {
    val scope = rememberScope()
    var ciF by remember { mutableStateOf("") }; var ciT by remember { mutableStateOf("") }
    var coF by remember { mutableStateOf("") }; var coT by remember { mutableStateOf("") }
    LaunchedEffect(id) {
        val sc = runCatching { m.ref("warehouses/$id/schedule").node() }.getOrElse { emptyMap() }
        ciF = sc.n("checkIn").s("from"); ciT = sc.n("checkIn").s("to"); coF = sc.n("checkOut").s("from"); coT = sc.n("checkOut").s("to")
    }
    Sheet("⏰ دوام: $name", onClose) {
        Hint("أوقات الدوام الخاصة بهذا الفرع تتقدّم على الإعدادات العامة للشركة")
        SectionTitle("🟢 نافذة الحضور")
        Row2 { TimeField("من", ciF, { ciF = it }, Modifier.weight(1f)); TimeField("إلى", ciT, { ciT = it }, Modifier.weight(1f)) }
        SectionTitle("🔴 نافذة الانصراف")
        Row2 { TimeField("من", coF, { coF = it }, Modifier.weight(1f)); TimeField("إلى", coT, { coT = it }, Modifier.weight(1f)) }
        Btn("💾 حفظ") {
            if (ciF.isBlank() || ciT.isBlank() || coF.isBlank() || coT.isBlank()) { Ui.err("أدخل جميع الأوقات"); return@Btn }
            scope.task {
                m.ref("warehouses/$id/schedule").put(mapOf("checkIn" to mapOf("from" to ciF, "to" to ciT), "checkOut" to mapOf("from" to coF, "to" to coT)))
                Ui.ok("تم حفظ أوقات الدوام"); onSaved()
            }
        }
        Btn("🗑 إزالة الدوام الخاص", color = C.Red) {
            scope.task { m.ref("warehouses/$id/schedule").del(); Ui.ok("تم إزالة الدوام الخاص بالفرع"); onSaved() }
        }
    }
}

@Composable
private fun WhGeoSheet(act: MainActivity, m: MgrModel, id: String, name: String, onClose: () -> Unit, onSaved: () -> Unit) {
    val scope = rememberScope()
    val st = remember(id) { MapState() }
    LaunchedEffect(id) {
        val gz = runCatching { m.ref("warehouses/$id/geoZone").node() }.getOrElse { emptyMap() }
        gz.d("lat")?.let { la -> st.lat = la; st.lng = gz.d("lng"); st.setRadius(gz.d("radius") ?: 300.0) }
    }
    Sheet("📍 موقع: $name", onClose) {
        Hint("حدّد موقع الفرع ونطاقه — لن يستطيع موظفو هذا الفرع البصمة خارج النطاق")
        MapPicker(act, st)
        Btn("💾 حفظ موقع الفرع", color = C.Green) {
            val la = st.lat; val ln = st.lng
            if (la == null || ln == null) { Ui.err("حدد الموقع على الخريطة أولاً"); return@Btn }
            scope.task {
                m.ref("warehouses/$id/geoZone").put(mapOf("lat" to la, "lng" to ln, "radius" to st.radius, "enabled" to true))
                Ui.ok("تم حفظ موقع الفرع ✅"); onSaved()
            }
        }
        Btn("🗑 إزالة موقع الفرع", color = C.Red) {
            scope.task { m.ref("warehouses/$id/geoZone").del(); Ui.ok("تمت إزالة موقع الفرع"); onSaved() }
        }
    }
}

// ==================== SETTINGS ====================
data class Zone(val lat: Double, val lng: Double, val radius: Double, val name: String)

@Composable
fun SettingsPage(act: MainActivity, m: MgrModel, reload: Int) {
    val scope = rememberScope()
    var r by remember { mutableIntStateOf(0) }
    var ciF by remember { mutableStateOf("08:00") }; var ciT by remember { mutableStateOf("09:00") }
    var coF by remember { mutableStateOf("16:00") }; var coT by remember { mutableStateOf("17:00") }
    var holidays by remember { mutableStateOf<List<Pair<String, Node>>>(emptyList()) }
    var hDate by remember { mutableStateOf("") }; var hName by remember { mutableStateOf("") }
    var bc by remember { mutableStateOf("") }
    var geoEnabled by remember { mutableStateOf(false) }
    val zones = remember { mutableStateListOf<Zone>() }
    val map = remember { MapState() }
    var zoneName by remember { mutableStateOf("") }
    var empSel by remember { mutableStateOf("") }
    var eCiF by remember { mutableStateOf("") }; var eCiT by remember { mutableStateOf("") }
    var eCoF by remember { mutableStateOf("") }; var eCoT by remember { mutableStateOf("") }
    var firstLoad by remember { mutableStateOf(true) }

    LaunchedEffect(reload, r) {
        val s = runCatching { m.ref("settings").node() }.getOrElse { emptyMap() }
        runCatching { m.loadEmployees() }
        ciF = s.n("checkIn").s("from").ifBlank { "08:00" }; ciT = s.n("checkIn").s("to").ifBlank { "09:00" }
        coF = s.n("checkOut").s("from").ifBlank { "16:00" }; coT = s.n("checkOut").s("to").ifBlank { "17:00" }
        holidays = s.n("holidays").children()
        if (firstLoad) {
            firstLoad = false
            val g = s.n("geoZone")
            geoEnabled = g.b("enabled") == true
            val zl = (g["zones"] as? List<*>)?.map { it.asNode() } ?: g.n("zones").values.map { it.asNode() }
            val list = if (zl.isNotEmpty()) zl.mapNotNull { z -> z.d("lat")?.let { Zone(it, z.d("lng") ?: 0.0, z.d("radius") ?: 300.0, z.s("name")) } }
            else g.d("lat")?.let { listOf(Zone(it, g.d("lng") ?: 0.0, g.d("radius") ?: 300.0, "النطاق الرئيسي")) } ?: emptyList()
            zones.clear(); zones.addAll(list)
            list.firstOrNull()?.let { z -> map.lat = z.lat; map.lng = z.lng; map.setRadius(z.radius); zoneName = z.name }
        }
    }
    LaunchedEffect(zones.toList()) { map.others = zones.map { Triple(it.lat, it.lng, it.radius) } }

    Page {
        // ---- time windows
        BCard {
            SectionTitle("⏰ نوافذ الوقت (عامة للشركة)")
            Hint("🟢 نافذة الحضور")
            Row2 { TimeField("من", ciF, { ciF = it }, Modifier.weight(1f)); TimeField("إلى", ciT, { ciT = it }, Modifier.weight(1f)) }
            Hint("🔴 نافذة الانصراف")
            Row2 { TimeField("من", coF, { coF = it }, Modifier.weight(1f)); TimeField("إلى", coT, { coT = it }, Modifier.weight(1f)) }
            Btn("💾 حفظ نوافذ الوقت") {
                scope.task {
                    m.ref("settings").patch(mapOf("checkIn" to mapOf("from" to ciF, "to" to ciT), "checkOut" to mapOf("from" to coF, "to" to coT)))
                    Ui.ok("تم حفظ نوافذ الوقت")
                }
            }
        }
        // ---- per-employee schedule (old employee modal "دوام خاص")
        BCard {
            SectionTitle("👤 دوام خاص لموظف")
            Hint("الأولوية: دوام الموظف ← دوام الفرع ← الإعدادات العامة")
            Select("الموظف", listOf("" to "اختر موظفاً...") + m.approved.entries.sortedBy { it.value.s("name") }.map { it.key to it.value.s("name") }, empSel, { id ->
                empSel = id
                val sc = m.employees[id]?.n("schedule") ?: emptyMap()
                eCiF = sc.n("checkIn").s("from"); eCiT = sc.n("checkIn").s("to"); eCoF = sc.n("checkOut").s("from"); eCoT = sc.n("checkOut").s("to")
            })
            if (empSel.isNotBlank()) {
                Row2 { TimeField("حضور من", eCiF, { eCiF = it }, Modifier.weight(1f)); TimeField("حضور إلى", eCiT, { eCiT = it }, Modifier.weight(1f)) }
                Row2 { TimeField("انصراف من", eCoF, { eCoF = it }, Modifier.weight(1f)); TimeField("انصراف إلى", eCoT, { eCoT = it }, Modifier.weight(1f)) }
                Row2 {
                    Btn("💾 حفظ", Modifier.weight(1f)) {
                        if (eCiF.isBlank() || eCiT.isBlank() || eCoF.isBlank() || eCoT.isBlank()) { Ui.err("أدخل جميع الأوقات"); return@Btn }
                        scope.task {
                            m.ref("employees/$empSel/schedule").put(mapOf("checkIn" to mapOf("from" to eCiF, "to" to eCiT), "checkOut" to mapOf("from" to eCoF, "to" to eCoT)))
                            m.loadEmployees(); Ui.ok("تم حفظ الدوام الخاص بالموظف")
                        }
                    }
                    Btn("🗑 إزالة", Modifier.weight(1f), C.Red) {
                        scope.task {
                            m.ref("employees/$empSel/schedule").del(); m.loadEmployees()
                            eCiF = ""; eCiT = ""; eCoF = ""; eCoT = ""
                            Ui.ok("تمت إزالة الدوام الخاص")
                        }
                    }
                }
            }
        }
        // ---- holidays
        BCard {
            SectionTitle("🎉 العطل الرسمية")
            Hint("يوم الجمعة عطلة أسبوعية تلقائياً")
            Row2 {
                com.hudhur.core.ui.DateField("التاريخ", hDate, { hDate = it }, Modifier.weight(1f))
                Field(hName, { hName = it }, "اسم العطلة", Modifier.weight(1f))
            }
            Btn("+ إضافة عطلة") {
                if (hDate.isBlank() || hName.isBlank()) { Ui.err("أدخل التاريخ والاسم"); return@Btn }
                scope.task(onError = { Ui.err("خطأ") }) {
                    m.ref("settings/holidays").add(mapOf("date" to hDate, "name" to hName.trim(), "active" to true))
                    Ui.ok("تمت إضافة العطلة"); hDate = ""; hName = ""; r++
                }
            }
            holidays.sortedBy { it.second.s("date") }.forEach { (id, h) ->
                Row(Modifier.fillMaxWidth().background(C.Surface).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(h.s("name"), fontWeight = FontWeight.Bold); Hint(h.s("date")) }
                    Btn("حذف", Modifier.width(70.dp), C.Red, small = true) {
                        scope.task(onError = { Ui.err("خطأ") }) { m.ref("settings/holidays/$id").del(); Ui.ok("تم حذف العطلة"); r++ }
                    }
                }
            }
        }
        // ---- broadcast
        BCard {
            SectionTitle("📢 إشعار جماعي")
            Field(bc, { bc = it }, "نص الإشعار لكل الموظفين", lines = 3)
            Btn("📤 إرسال للجميع", color = C.Blue) {
                val msg = bc.trim()
                if (msg.isEmpty()) { Ui.err("اكتب الرسالة"); return@Btn }
                scope.task {
                    m.loadEmployees()
                    val ids = m.approved.keys
                    if (ids.isEmpty()) { Ui.err("لا يوجد موظفون"); return@task }
                    val ts = T.iso()
                    for (id in ids) m.ref("notifications/$id").add(mapOf("type" to "broadcast", "message" to msg, "timestamp" to ts, "read" to false))
                    Ui.ok("تم الإرسال لـ ${ids.size} موظف"); bc = ""
                }
            }
        }
        // ---- company geozone
        BCard {
            SectionTitle("🌍 النطاق الجغرافي للشركة")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("تفعيل قيد الموقع لكل الموظفين", Modifier.weight(1f))
                Switch(geoEnabled, { geoEnabled = it }, colors = SwitchDefaults.colors(checkedTrackColor = C.Gold))
            }
            Hint("يمكن إضافة عدة نطاقات — يُقبل البصم إذا كان الموظف داخل أي منها. موقع الفرع (إن وُجد) يتقدّم على نطاق الشركة.")
            Field(zoneName, { zoneName = it }, "اسم النطاق (اختياري)")
            MapPicker(act, map)
            Btn("+ إضافة هذا النطاق", color = C.Surface) {
                val la = map.lat; val ln = map.lng
                if (la == null || ln == null) { Ui.err("يرجى تحديد موقع على الخريطة أولاً"); return@Btn }
                val n = zoneName.trim().ifEmpty { "نطاق ${zones.size + 1}" }
                zones.add(Zone(la, ln, map.radius, n)); zoneName = ""
                Ui.ok("تمت إضافة \"$n\" ✅")
            }
            if (zones.isNotEmpty()) {
                Hint("النطاقات المضافة (${zones.size})")
                zones.toList().forEachIndexed { i, z ->
                    Row(Modifier.fillMaxWidth().background(C.Surface).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("📍 " + z.name, color = C.Gold, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Hint("نصف القطر: " + radiusText(z.radius), size = 11)
                        }
                        GhostBtn("✏️ تعديل") {
                            map.lat = z.lat; map.lng = z.lng; map.setRadius(z.radius); zoneName = z.name
                            zones.removeAt(i)
                            Ui.toast("عدّل الموقع ثم اضغط \"+ إضافة هذا النطاق\"")
                        }
                        GhostBtn("✕", color = C.Red) { zones.removeAt(i) }
                    }
                }
            }
            Btn("💾 حفظ إعدادات الموقع", color = C.Green) {
                val la = map.lat; val ln = map.lng
                if (la != null && ln != null) {
                    val exists = zones.any { kotlin.math.abs(it.lat - la) < 0.0001 && kotlin.math.abs(it.lng - ln) < 0.0001 }
                    if (!exists) zones.add(Zone(la, ln, map.radius, zoneName.trim().ifEmpty { if (zones.isEmpty()) "النطاق الرئيسي" else "نطاق ${zones.size + 1}" }))
                }
                if (zones.isEmpty() && geoEnabled) { Ui.err("يرجى تحديد نطاق واحد على الأقل على الخريطة"); return@Btn }
                scope.task {
                    m.ref("settings/geoZone").put(mapOf("enabled" to geoEnabled, "zones" to zones.map { mapOf("lat" to it.lat, "lng" to it.lng, "radius" to it.radius, "name" to it.name) }))
                    Ui.ok("تم حفظ إعدادات الموقع الجغرافي ✅")
                }
            }
        }
    }
}
