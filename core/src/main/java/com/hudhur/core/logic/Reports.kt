package com.hudhur.core.logic

import com.hudhur.core.data.Node
import com.hudhur.core.data.children
import com.hudhur.core.data.has
import com.hudhur.core.data.l
import com.hudhur.core.data.n
import com.hudhur.core.data.s
import java.time.Duration
import kotlin.math.max
import kotlin.math.roundToLong

data class DayRec(var inTs: String? = null, var outTs: String? = null, var delayMins: Long = 0)

/** records → empId → localDate → first in / first out (+ delay of the first in). */
fun buildRecordsMap(records: Node): Map<String, Map<String, DayRec>> {
    val out = HashMap<String, HashMap<String, DayRec>>()
    for ((_, r) in records.children()) {
        val eid = r.s("empId"); val ts = r.s("timestamp")
        if (eid.isEmpty() || ts.isEmpty()) continue
        val d = T.parseIso(ts)?.let { T.dateStr(it) } ?: continue
        val rec = out.getOrPut(eid) { HashMap() }.getOrPut(d) { DayRec() }
        when (r.s("type")) {
            "in" -> if (rec.inTs == null) { rec.inTs = ts; rec.delayMins = r.l("delayMins") }
            "out" -> if (rec.outTs == null) rec.outTs = ts
        }
    }
    return out
}

/** empId → date → item (last one wins, like the old object assignment). */
fun byEmpDate(items: Node): Map<String, Map<String, Node>> {
    val out = HashMap<String, HashMap<String, Node>>()
    for ((_, x) in items.children()) { if (x.s("empId").isEmpty()) continue; out.getOrPut(x.s("empId")) { HashMap() }[x.s("date")] = x }
    return out
}

data class ReportRow(val emp: String, val date: String, val inT: String, val outT: String, val hrs: String, val delay: String, val note: String, val noteType: String)
data class DelayRow(val name: String, var days: Int = 0, var totalMins: Long = 0)
data class ReportStats(var total: Int = 0, var present: Int = 0, var absent: Int = 0, var onLeave: Int = 0, var excused: Int = 0, var holidays: Int = 0, var totalDelayMins: Long = 0, var totalWorkMins: Long = 0)
data class Report(val rows: List<ReportRow>, val stats: ReportStats, val delays: List<DelayRow>, val leaveTypeCounts: Map<String, Int>)

/** Exact port of the old generateReport(). */
fun generateReport(company: Node, employees: List<Pair<String, Node>>, from: String, to: String): Report {
    val settings = company.n("settings")
    val records = buildRecordsMap(company.n("records"))
    val excuses = byEmpDate(company.n("excuses"))
    val leaves = byEmpDate(company.n("leaves"))
    val plRecs = company.n("partialLeaveRecords")
    val rows = mutableListOf<ReportRow>()
    val st = ReportStats()
    val delayMap = LinkedHashMap<String, DelayRow>()
    val leaveCounts = LinkedHashMap<String, Int>()
    val range = T.dates(from, to)
    for ((eid, emp) in employees) {
        val name = emp.s("name")
        val dm = delayMap.getOrPut(eid) { DelayRow(name) }
        for (date in range) {
            if (Holidays.isHoliday(date, settings)) {
                rows += ReportRow(name, date, "--", "--", "--", "--", "🎉 عطلة", "holiday"); st.holidays++; st.total++; continue
            }
            val lv = leaves[eid]?.get(date)
            if (lv != null && lv.s("status") == "approved") {
                val lt = lv.s("leaveType").ifEmpty { "paid" }
                if (lt != "partial") {
                    val lbl = REPORT_LEAVE[lt] ?: "🌴 إجازة"
                    rows += ReportRow(name, date, "--", "--", "--", "--", lbl, "leave"); st.onLeave++; st.total++
                    leaveCounts[lbl] = (leaveCounts[lbl] ?: 0) + 1; continue
                }
                val pl = plRecs.n(eid).n(date)
                val hasDep = pl.has("departureAt"); val hasRet = pl.has("returnAt")
                val dayRec = records[eid]?.get(date) ?: DayRec()
                val exc = excuses[eid]?.get(date)
                var partialDelay = 0L
                if (lv.has("fromTime") && lv.has("toTime")) {
                    val f = T.mins(lv.s("fromTime")); val t = T.mins(lv.s("toTime")); if (t > f) partialDelay = (t - f).toLong()
                }
                val tl = if (lv.has("fromTime") && lv.has("toTime")) " (${lv.s("fromTime")}–${lv.s("toTime")})" else ""
                if (hasDep && hasRet) {
                    val d = dayRec.delayMins
                    if (d > 0) { dm.days++; dm.totalMins += d; st.totalDelayMins += d }
                    rows += ReportRow(name, date, T.f12(pl.s("departureAt")), T.f12(pl.s("returnAt")), "—", if (d > 0) "$d د" else "—", "✅ مكتمل + ⏱ زمنية$tl", "present")
                    st.present++; st.total++; leaveCounts["⏱ زمنية"] = (leaveCounts["⏱ زمنية"] ?: 0) + 1
                } else {
                    val total = dayRec.delayMins + partialDelay
                    val (note, type) = when {
                        hasDep && !hasRet -> { st.absent++; "❌ بصّم المغادرة — لم يسجل العودة (⏱ زمنية غير مكتملة$tl)" to "absent" }
                        !hasDep && !hasRet -> if (exc?.s("status") == "approved") { st.excused++; "📝 غائب — معذور" to "excused" }
                            else { st.absent++; "❌ غائب (⏱ إجازة زمنية لم يبصم$tl)" to "absent" }
                        else -> { st.absent++; "❌ إجازة زمنية غير مكتملة$tl" to "absent" }
                    }
                    if (total > 0) { dm.days++; dm.totalMins += total; st.totalDelayMins += total }
                    st.total++
                    rows += ReportRow(name, date, if (hasDep) T.f12(pl.s("departureAt")) else "--", if (hasRet) T.f12(pl.s("returnAt")) else "--", "--", if (total > 0) "$total د" else "—", note, type)
                }
                continue
            }
            val r = records[eid]?.get(date) ?: DayRec()
            val exc = excuses[eid]?.get(date)
            val excOk = exc?.s("status") == "approved"
            var hrs = "--"
            val (note, type) = when {
                r.inTs != null && r.outTs != null -> {
                    val diff = Duration.between(T.parseIso(r.inTs), T.parseIso(r.outTs)).toMinutes() / 60.0
                    hrs = "%.1f س".format(diff); st.totalWorkMins += (diff * 60).roundToLong(); st.present++; "✅ مكتمل" to "present"
                }
                r.inTs != null -> if (excOk) { st.excused++; "📝 حضر — معذور" to "excused" } else { st.absent++; "❌ حضر — لم يسجل انصراف" to "absent" }
                r.outTs != null && excOk -> { st.excused++; "🚪 انصرف (بعذر)" to "excused" }
                excOk -> { st.excused++; "📝 معذور" to "excused" }
                else -> { st.absent++; "❌ غائب" to "absent" }
            }
            if (r.delayMins > 0) { dm.days++; dm.totalMins += r.delayMins; st.totalDelayMins += r.delayMins }
            st.total++
            rows += ReportRow(name, date, T.f12(r.inTs), T.f12(r.outTs), hrs, if (r.delayMins > 0) "${r.delayMins} د" else "—", note, type)
        }
    }
    return Report(rows, st, delayMap.values.filter { it.totalMins > 0 }.sortedByDescending { it.totalMins }, leaveCounts)
}

data class PayDay(val date: String, val status: String, val note: String, val inTs: String?, val outTs: String?)
data class PayRow(
    val eid: String, val name: String, val empId: String, val warehouseName: String, val salary: Double,
    val absentDays: Int, val leaveDays: Int, val deductPct: Double, val deduction: Long, val net: Long, val days: List<PayDay>,
)
data class Payroll(val rows: List<PayRow>, val month: String, val workingDays: Int) {
    val totalSalary get() = rows.sumOf { it.salary }
    val totalDeduction get() = rows.sumOf { it.deduction }
    val totalNet get() = rows.sumOf { it.net }
}

/** Exact port of calculatePayroll(): (salary ÷ working days) × absent days × deduction %. */
fun calculatePayroll(company: Node, employees: List<Pair<String, Node>>, month: String): Payroll {
    val settings = company.n("settings")
    val records = buildRecordsMap(company.n("records"))
    val excuses = byEmpDate(company.n("excuses"))
    val leaves = byEmpDate(company.n("leaves"))
    val first = "$month-01"
    val ym = java.time.YearMonth.parse(month)
    var last = ym.atEndOfMonth().toString()
    val today = T.dateStr()
    if (last > today) last = today
    val range = T.dates(first, last)
    val working = range.count { !Holidays.isHoliday(it, settings) }
    val rows = employees.map { (eid, emp) ->
        var absent = 0; var leave = 0
        val days = range.map { date ->
            val lv = leaves[eid]?.get(date)
            val r = records[eid]?.get(date) ?: DayRec()
            val exc = excuses[eid]?.get(date)
            when {
                Holidays.isHoliday(date, settings) -> PayDay(date, "holiday", "عطلة", r.inTs, r.outTs)
                lv != null && lv.s("status") == "approved" && lv.s("leaveType").ifEmpty { "paid" } != "partial" -> {
                    leave++; PayDay(date, "leave", LEAVE_MGR[lv.s("leaveType").ifEmpty { "paid" }] ?: "إجازة", r.inTs, r.outTs)
                }
                r.inTs != null -> PayDay(date, "present", "", r.inTs, r.outTs)
                exc?.s("status") == "approved" -> PayDay(date, "excused", "عذر مقبول", r.inTs, r.outTs)
                else -> { absent++; PayDay(date, "absent", "غياب", r.inTs, r.outTs) }
            }
        }
        val salary = (emp["salary"] as? Number)?.toDouble() ?: emp.s("salary").toDoubleOrNull() ?: 0.0
        val pct = if (emp["deductionPercent"] != null) ((emp["deductionPercent"] as? Number)?.toDouble() ?: emp.s("deductionPercent").toDoubleOrNull() ?: 0.0) else 100.0
        val daily = if (working > 0) salary / working else 0.0
        val ded = Math.round(absent * daily * (pct / 100))
        PayRow(eid, emp.s("name"), emp.s("empId").ifEmpty { "--" }, emp.s("warehouseName").ifEmpty { "--" }, salary, absent, leave, pct, ded, max(0, Math.round(salary - ded)), days)
    }
    return Payroll(rows, month, working)
}

/** Status of one employee on one day, as shown on the dashboard / attendance page. */
fun dayStatus(td: Node, onLeave: Boolean, excuse: Node?, holiday: Boolean = false): Pair<String, String> = when {
    holiday -> "🎉 عطلة" to "gold"
    onLeave -> "🌴 إجازة" to "purple"
    td.has("checkIn") && td.has("checkOut") -> "🚪 انصرف" to "blue"
    td.has("checkIn") -> "✅ حاضر" to "green"
    td.has("checkOut") && excuse?.s("status") == "approved" -> "🚪 انصرف (بعذر)" to "blue"
    excuse?.s("status") == "approved" -> "📝 معذور" to "gold"
    else -> "❌ غائب" to "red"
}
