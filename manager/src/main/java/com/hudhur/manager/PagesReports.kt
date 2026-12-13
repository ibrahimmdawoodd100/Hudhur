package com.hudhur.manager

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.hudhur.core.backup.Backup
import com.hudhur.core.backup.BackupHeader
import com.hudhur.core.data.Node
import com.hudhur.core.data.s
import com.hudhur.core.data.node
import com.hudhur.core.logic.Payroll
import com.hudhur.core.logic.Report
import com.hudhur.core.logic.T
import com.hudhur.core.logic.calculatePayroll
import com.hudhur.core.logic.generateReport
import com.hudhur.core.ui.BCard
import com.hudhur.core.ui.Btn
import com.hudhur.core.ui.C
import com.hudhur.core.ui.Confirm
import com.hudhur.core.ui.DateField
import com.hudhur.core.ui.Empty
import com.hudhur.core.ui.Field
import com.hudhur.core.ui.Hint
import com.hudhur.core.ui.Page
import com.hudhur.core.ui.Printer
import com.hudhur.core.ui.Row2
import com.hudhur.core.ui.SectionTitle
import com.hudhur.core.ui.Select
import com.hudhur.core.ui.Stat
import com.hudhur.core.ui.Ui
import com.hudhur.core.ui.rememberScope
import com.hudhur.core.ui.task
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

private fun noteColor(t: String) = when (t) {
    "present" -> C.Green; "absent" -> C.Red; "excused" -> C.Blue; "leave" -> C.Purple; "holiday" -> C.Gold; else -> C.Text2
}

/** Reads only what the reports need (works offline from the local copy). */
private suspend fun companyForReports(m: MgrModel): Node = mapOf(
    "records" to m.ref("records").node(), "excuses" to m.ref("excuses").node(), "leaves" to m.ref("leaves").node(),
    "settings" to m.ref("settings").node(), "partialLeaveRecords" to m.ref("partialLeaveRecords").node(),
)

/** A simple horizontally scrollable table. */
@Composable
fun Table(head: List<String>, rows: List<List<Pair<String, Color>>>, widths: List<Int>, onRow: ((Int) -> Unit)? = null, below: (@Composable (Int) -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        Row(Modifier.background(C.Surface).padding(vertical = 8.dp)) {
            head.forEachIndexed { i, h -> Text(h, Modifier.width(widths[i].dp).padding(horizontal = 6.dp), color = C.Gold, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
        }
        rows.forEachIndexed { ri, r ->
            Row(Modifier.then(if (onRow != null) Modifier.clickable { onRow(ri) } else Modifier).padding(vertical = 7.dp)) {
                r.forEachIndexed { i, (t, c) -> Text(t, Modifier.width(widths[i].dp).padding(horizontal = 6.dp), color = c, fontSize = 12.sp) }
            }
            below?.invoke(ri)
        }
    }
}

// ==================== REPORTS ====================
@Composable
fun ReportsPage(m: MgrModel) {
    val scope = rememberScope()
    val ctx = LocalContext.current
    val today = T.dateStr()
    var type by remember { mutableStateOf("daily") }
    var from by remember { mutableStateOf(today) }
    var to by remember { mutableStateOf(today) }
    var wh by remember { mutableStateOf("all") }
    var emp by remember { mutableStateOf("all") }
    var rep by remember { mutableStateOf<Report?>(null) }
    var repEmp by remember { mutableStateOf("all") }

    fun updateDates() {
        val now = LocalDate.parse(today)
        var f: LocalDate; var t: LocalDate
        when (type) {
            "daily" -> { f = now; t = now }
            "weekly" -> { f = now.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY)); t = f.plusDays(6) }
            else -> { f = now.withDayOfMonth(1); t = YearMonth.from(now).atEndOfMonth() }
        }
        if (t.isAfter(now)) t = now
        if (f.isAfter(now)) f = now
        from = f.toString(); to = t.toString()
    }
    LaunchedEffect(type) { updateDates() }
    LaunchedEffect(Unit) { runCatching { m.loadEmployees(); if (m.warehouses.isEmpty()) m.loadAll() } }

    Page {
        BCard {
            SectionTitle("📊 التقارير")
            Select("نوع التقرير", listOf("daily" to "يومي", "weekly" to "أسبوعي", "monthly" to "شهري"), type, { type = it })
            Row2 {
                DateField("من", from, { from = it }, Modifier.weight(1f), max = today)
                DateField("إلى", to, { to = it }, Modifier.weight(1f), max = today)
            }
            Select("الفرع", whOptions(m), wh, { wh = it })
            Select("الموظف", listOf("all" to "كل الموظفين") + m.approved.entries.sortedBy { it.value.s("name") }.map { it.key to it.value.s("name").ifBlank { it.key } }, emp, { emp = it })
            Btn("📊 إنشاء التقرير") {
                if (from.isBlank() || to.isBlank()) { Ui.err("اختر نطاق التاريخ"); return@Btn }
                if (from > today || to > today) { Ui.err("لا يمكن اختيار تاريخ مستقبلي"); return@Btn }
                scope.task("جاري إنشاء التقرير...") {
                    val company = companyForReports(m)
                    val list = m.approved.entries.filter { (id, e) -> (wh == "all" || e.s("warehouseId") == wh) && (emp == "all" || id == emp) }.map { it.key to it.value }
                    rep = generateReport(company, list, from, to); repEmp = emp
                }
            }
        }
        val r = rep ?: return@Page
        val st = r.stats
        val single = repEmp != "all"
        if (single) {
            BCard(border = C.Purple) {
                SectionTitle("👤 ملخص الموظف: " + (m.employees[repEmp]?.s("name") ?: repEmp), C.Purple)
                Row2 { Stat("${st.present}", "أيام الحضور", C.Green, Modifier.weight(1f)); Stat("${st.holidays}", "أيام العطل", C.Gold, Modifier.weight(1f)); Stat("${st.onLeave}", "أيام الإجازة", C.Purple, Modifier.weight(1f)) }
                Row2 { Stat("${st.absent}", "أيام الغياب", C.Red, Modifier.weight(1f)); Stat("${st.excused}", "معذور", C.Blue, Modifier.weight(1f)) }
                Row2 { Stat(T.fmtMins(st.totalWorkMins), "⏱ إجمالي ساعات العمل", C.Green, Modifier.weight(1f)); Stat(T.fmtMins(st.totalDelayMins), "🔴 إجمالي التأخير", C.Orange, Modifier.weight(1f)) }
                Text("🌴 تفصيل الإجازات:", color = C.Gold, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                if (r.leaveTypeCounts.isEmpty()) Hint("لا توجد إجازات") else r.leaveTypeCounts.forEach { (l, c) -> Text("$l: $c", fontSize = 13.sp) }
            }
        } else {
            Row2 { Stat("${st.total}", "إجمالي", C.Text, Modifier.weight(1f)); Stat("${st.present}", "حضور كامل", C.Green, Modifier.weight(1f)); Stat("${st.absent}", "غياب", C.Red, Modifier.weight(1f)) }
            Row2 { Stat("${st.onLeave}", "إجازات", C.Purple, Modifier.weight(1f)); Stat("${st.excused}", "معذور", C.Blue, Modifier.weight(1f)); Stat("${st.holidays}", "عطلات", C.Gold, Modifier.weight(1f)) }
            val delays = r.delays.filter { it.totalMins > 0 }.sortedByDescending { it.totalMins }
            if (delays.isNotEmpty()) BCard {
                SectionTitle("⏰ ملخص التأخيرات", C.Orange)
                Table(listOf("الموظف", "أيام التأخير", "إجمالي التأخير", "متوسط/يوم"),
                    delays.map { d -> listOf(d.name to C.Text, "${d.days} يوم" to C.Text, "${d.totalMins} د" to C.Orange, (if (d.days > 0) "${d.totalMins / d.days} د" else "—") to C.Text) },
                    listOf(130, 90, 100, 90))
            }
        }
        BCard {
            SectionTitle(if (single) "📋 تفصيل كل يوم" else "📋 جدول التقرير (أول 50 سجل)")
            val shown = if (single) r.rows else r.rows.take(50)
            if (shown.isEmpty()) Empty("📋", "لا توجد بيانات")
            else Table(listOf("الموظف", "التاريخ", "الحضور", "الانصراف", "الساعات", "التأخير", "ملاحظات"),
                shown.map { x -> listOf(x.emp to C.Text, x.date to C.Text2, x.inT to C.Text, x.outT to C.Text, x.hrs to C.Text, x.delay to C.Orange, x.note to noteColor(x.noteType)) },
                listOf(120, 95, 80, 80, 60, 60, 220))
            Btn("🖨️ طباعة / حفظ PDF", color = C.Blue) {
                val whName = if (wh == "all") "جميع الفروع" else m.warehouses[wh]?.s("name") ?: wh
                val empName = if (repEmp == "all") "كل الموظفين" else m.employees[repEmp]?.s("name") ?: repEmp
                val e = Printer::esc
                val body = r.rows.joinToString("") { x -> "<tr><td>${e(x.emp)}</td><td>${x.date}</td><td>${x.inT}</td><td>${x.outT}</td><td>${x.hrs}</td><td style=\"color:#f97316\">${x.delay}</td><td class=\"note-${x.noteType}\">${e(x.note)}</td></tr>" }
                Printer.html(ctx, "تقرير الحضور", "<!DOCTYPE html><html lang=\"ar\" dir=\"rtl\"><head><meta charset=\"UTF-8\"><style>${Printer.CSS}</style></head><body>" +
                    "<h1>${e(m.companyName)} — تقرير الحضور</h1><div class=\"sub\">الفترة: $from — $to | الفرع: ${e(whName)} | الموظف: ${e(empName)}</div>" +
                    "<table><thead><tr><th>الموظف</th><th>التاريخ</th><th>الحضور</th><th>الانصراف</th><th>الساعات</th><th>التأخير</th><th>ملاحظات</th></tr></thead><tbody>$body</tbody></table></body></html>")
            }
        }
    }
}

// ==================== PAYROLL ====================
@Composable
fun PayrollPage(m: MgrModel) {
    val scope = rememberScope()
    val ctx = LocalContext.current
    var month by remember { mutableStateOf(T.dateStr().take(7)) }
    var wh by remember { mutableStateOf("all") }
    var emp by remember { mutableStateOf("all") }
    var pr by remember { mutableStateOf<Payroll?>(null) }
    var open by remember { mutableIntStateOf(-1) }
    LaunchedEffect(Unit) { runCatching { m.loadEmployees(); if (m.warehouses.isEmpty()) m.loadAll() } }
    val empOpts = listOf("all" to "كل الموظفين") + m.approved.entries.filter { wh == "all" || it.value.s("warehouseId") == wh }
        .sortedBy { it.value.s("name") }.map { it.key to it.value.s("name").ifBlank { it.key } }
    Page {
        BCard {
            SectionTitle("💰 الرواتب")
            Hint("الاستقطاع = (الراتب ÷ أيام العمل بالشهر) × أيام الغياب × نسبة الاستقطاع")
            val months = (0 until 12).map { YearMonth.parse(T.dateStr().take(7)).minusMonths(it.toLong()).toString() }
            Select("الشهر", months.map { it to it }, month, { month = it })
            Select("الفرع", whOptions(m), wh, { wh = it; if (empOpts.none { o -> o.first == emp }) emp = "all" })
            Select("الموظف", empOpts, if (empOpts.any { it.first == emp }) emp else "all", { emp = it })
            Btn("💰 احتساب الرواتب") {
                scope.task("جاري احتساب الرواتب...") {
                    val company = companyForReports(m)
                    val list = m.approved.entries.filter { (id, e) -> (wh == "all" || e.s("warehouseId") == wh) && (emp == "all" || id == emp) }.map { it.key to it.value }
                    pr = calculatePayroll(company, list, month); open = -1
                }
            }
        }
        val p = pr ?: return@Page
        Row2 { Stat("${p.workingDays}", "أيام العمل بالشهر", C.Text, Modifier.weight(1f)); Stat("%,.0f".format(p.totalSalary), "إجمالي الرواتب الأساسية", C.Gold, Modifier.weight(1f)) }
        Row2 { Stat("%,d".format(p.totalDeduction), "إجمالي الاستقطاعات", C.Red, Modifier.weight(1f)); Stat("%,d".format(p.totalNet), "إجمالي الصافي", C.Green, Modifier.weight(1f)) }
        if (p.rows.isEmpty()) { Empty("💰", "لا توجد نتائج مطابقة للفلترة المحددة"); return@Page }
        p.rows.forEachIndexed { i, r ->
            BCard(onClick = { open = if (open == i) -1 else i }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text((if (open == i) "▴ " else "▾ ") + r.name, fontWeight = FontWeight.Bold)
                        Hint("${r.empId} • ${r.warehouseName}")
                    }
                    Text("%,d".format(r.net), color = C.Green, fontWeight = FontWeight.Black, fontSize = 17.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Hint("الراتب: " + "%,.0f".format(r.salary)); Hint("غياب: ${r.absentDays}", C.Orange); Hint("إجازة: ${r.leaveDays}", C.Purple); Hint("استقطاع: " + "%,d".format(r.deduction), C.Red)
                }
                if (open == i) {
                    Text("📋 تفاصيل أيام ${r.name}", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Table(listOf("التاريخ", "الحالة", "الحضور", "الانصراف"), r.days.map { d ->
                        val (lbl, c) = when (d.status) {
                            "present" -> "حاضر" to C.Green; "absent" -> "غائب" to C.Red; "leave" -> "إجازة: ${d.note}" to C.Purple
                            "excused" -> "عذر مقبول" to C.Blue; "holiday" -> "عطلة" to C.Text2; else -> d.status to C.Text2
                        }
                        listOf(d.date to C.Text, lbl to c, (if (d.inTs != null) T.f12(d.inTs) else "--") to C.Text, (if (d.outTs != null) T.f12(d.outTs) else "--") to C.Text)
                    }, listOf(95, 140, 80, 80))
                }
            }
        }
        Btn("🖨️ طباعة كشف الرواتب / PDF", color = C.Blue) {
            val e = Printer::esc
            val rows = p.rows.joinToString("") { r -> "<tr><td>${e(r.name)}</td><td>${e(r.empId)}</td><td>${e(r.warehouseName)}</td><td>${"%,.0f".format(r.salary)}</td><td style=\"color:#ef4444\">${r.absentDays}</td><td style=\"color:#8b5cf6\">${r.leaveDays}</td><td style=\"color:#ef4444\">${"%,d".format(r.deduction)}</td><td style=\"color:#22c55e;font-weight:700\">${"%,d".format(r.net)}</td></tr>" }
            val lbl = mapOf("present" to "حاضر", "absent" to "غائب", "leave" to "إجازة", "excused" to "عذر مقبول", "holiday" to "عطلة")
            val details = p.rows.joinToString("") { r ->
                val dr = r.days.joinToString("") { d -> "<tr><td>${d.date}</td><td>${lbl[d.status] ?: d.status}${if (d.status == "leave" && d.note.isNotBlank()) " — " + e(d.note) else ""}</td><td>${if (d.inTs != null) T.f12(d.inTs) else "--"}</td><td>${if (d.outTs != null) T.f12(d.outTs) else "--"}</td></tr>" }
                "<div style=\"page-break-inside:avoid;margin-top:24px\"><h2>📋 تفاصيل أيام: ${e(r.name)} (${e(r.empId)}) — ${e(r.warehouseName)}</h2><table><thead><tr><th>التاريخ</th><th>الحالة</th><th>الحضور</th><th>الانصراف</th></tr></thead><tbody>$dr</tbody></table></div>"
            }
            Printer.html(ctx, "كشف الرواتب", "<!DOCTYPE html><html lang=\"ar\" dir=\"rtl\"><head><meta charset=\"UTF-8\"><style>${Printer.CSS}</style></head><body>" +
                "<h1>💰 كشف الرواتب — ${e(m.companyName)}</h1><div class=\"sub\">شهر: ${p.month}</div>" +
                "<table><thead><tr><th>الموظف</th><th>الرقم الوظيفي</th><th>الفرع</th><th>الراتب الأساسي</th><th>أيام الغياب</th><th>أيام الإجازة</th><th>مبلغ الاستقطاع</th><th>الصافي</th></tr></thead><tbody>$rows</tbody>" +
                "<tfoot><tr><td colspan=\"7\" style=\"font-weight:900;text-align:left\">إجمالي الصافي</td><td style=\"font-weight:900;color:#22c55e\">${"%,d".format(p.totalNet)}</td></tr></tfoot></table>$details</body></html>")
        }
    }
}

// ==================== BACKUP (new: local copy + export / import) ====================
@Composable
fun BackupPage(act: MainActivity, m: MgrModel) {
    val scope = rememberScope()
    val ctx = LocalContext.current
    var r by remember { mutableIntStateOf(0) }
    var files by remember { mutableStateOf<List<File>>(emptyList()) }
    var last by remember { mutableStateOf(0L) }
    var folder by remember { mutableStateOf<Uri?>(null) }
    var pending by remember { mutableStateOf<Pair<BackupHeader, Node>?>(null) }
    var confirmText by remember { mutableStateOf("") }
    LaunchedEffect(r) { files = Backup.list(ctx, m.cid); last = Backup.lastBackup(ctx, m.cid); folder = Backup.folder(ctx) }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) { Backup.setFolder(ctx, uri); Ui.ok("تم اختيار مجلد النسخ ✅"); r++ }
    }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.task("جاري فتح النسخة...") {
            val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw com.hudhur.core.data.AppError("تعذّر قراءة الملف")
            pending = Backup.decrypt(bytes, m.backupKey(), m.cid)
            confirmText = ""
        }
    }
    fun share(f: File) {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "application/octet-stream"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, f.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    Page {
        BCard(border = C.Green) {
            SectionTitle("🛡️ نسخ بيانات الشركة", C.Green)
            Hint("• كل بيانات الشركة محفوظة على هذا الموبايل أولاً بأول (تعمل حتى بدون إنترنت وتُزامَن تلقائياً).", C.Text, 13)
            Hint("• يُحفظ يومياً ملف نسخة مشفّر على الموبايل (آخر 30 نسخة)، ونسخة أخرى عند المورد.", C.Text, 13)
            Hint("• الملف مشفّر بمفتاح خاص بشركتك فقط — لا يمكن لأي شركة أخرى فتحه أو استرجاعه حتى لو حصلت عليه.", C.Text, 13)
            Hint("• عند تغيير الموبايل: سجّل الدخول بحسابك على الموبايل الجديد فتظهر بياناتك تلقائياً، أو استورد ملف النسخة من هنا.", C.Text, 13)
            Hint("آخر نسخة: " + (if (last > 0) T.dateTimeMs(last) else "لا توجد بعد"), C.Gold, 13)
            Btn("💾 نسخ الآن", color = C.Green) {
                scope.task("جاري إنشاء النسخة...") { val f = m.backupNow(); Ui.ok("تم حفظ النسخة: ${f.name}"); r++ }
            }
        }
        BCard {
            SectionTitle("📁 مجلد إضافي للنسخ (اختياري)")
            Hint("اختر مجلداً (مثلاً على Google Drive أو بطاقة الذاكرة) لتُحفظ فيه نسخة من كل ملف تلقائياً — مفيد إذا ضاع الموبايل.")
            Hint(if (folder != null) "✅ المجلد: " + (folder?.lastPathSegment ?: "") else "لم يتم اختيار مجلد", if (folder != null) C.Green else C.Text2)
            Row2 {
                Btn("📂 اختيار مجلد", Modifier.weight(1f), C.Blue) { pickFolder.launch(null) }
                if (folder != null) Btn("إلغاء المجلد", Modifier.weight(1f), C.Surface) { Backup.setFolder(ctx, null); r++ }
            }
        }
        BCard {
            SectionTitle("📥 استيراد نسخة")
            Hint("اختر ملف نسخة (.bsm) لشركتك لاسترجاع البيانات منه. ملفات الشركات الأخرى تُرفض تلقائياً.")
            Btn("📥 اختيار ملف نسخة", color = C.Purple) { pickFile.launch(arrayOf("*/*")) }
        }
        SectionTitle("النسخ المحفوظة على هذا الموبايل (${files.size})")
        if (files.isEmpty()) Empty("🗂️", "لا توجد نسخ بعد")
        files.forEach { f ->
            BCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(T.dateTimeMs(f.lastModified()), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Hint("${f.length() / 1024} KB")
                    }
                    Btn("📤 مشاركة", Modifier.width(100.dp), C.Blue, small = true) { share(f) }
                    Btn("↩️", Modifier.width(56.dp), C.Surface, small = true) {
                        scope.task("جاري فتح النسخة...") { pending = Backup.decrypt(f.readBytes(), m.backupKey(), m.cid); confirmText = "" }
                    }
                }
            }
        }
    }
    pending?.let { (h, data) ->
        androidx.compose.material3.AlertDialog(onDismissRequest = { pending = null }, containerColor = C.Card,
            title = { Text("↩️ استرجاع نسخة", fontWeight = FontWeight.Black) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("الشركة: ${h.companyName}")
                    Text("تاريخ النسخة: ${T.dateTimeMs(h.createdAt)}")
                    Text("الموظفون في النسخة: ${(data["employees"] as? Map<*, *>)?.size ?: 0}")
                    Text("⚠️ سيتم استبدال بيانات الشركة الحالية (الموظفون، السجلات، الإعدادات...) ببيانات هذه النسخة.", color = C.Red, fontSize = 13.sp)
                    Field(confirmText, { confirmText = it }, "اكتب: استرجاع")
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton({
                    if (confirmText.trim() != "استرجاع") { Ui.err("اكتب كلمة: استرجاع للتأكيد"); return@TextButton }
                    pending = null
                    scope.task("جاري الاسترجاع...") {
                        runCatching { m.backupNow() } // safety copy of the current state first
                        Backup.restore(m.db, m.cid, data)
                        m.loadAll(); Ui.ok("تم استرجاع النسخة ✅"); r++
                    }
                }) { Text("استرجاع", color = C.Red) }
            },
            dismissButton = { androidx.compose.material3.TextButton({ pending = null }) { Text("إلغاء", color = C.Text2) } })
    }
}
