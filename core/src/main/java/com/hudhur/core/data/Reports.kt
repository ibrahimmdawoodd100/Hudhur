package com.hudhur.core.data

import com.hudhur.core.model.Attendance
import com.hudhur.core.model.Branch
import com.hudhur.core.model.EmployeeRequest
import com.hudhur.core.model.Member
import com.hudhur.core.model.PunchType
import com.hudhur.core.model.RequestStatus
import com.hudhur.core.model.RequestType
import com.hudhur.core.model.Shift
import com.hudhur.core.util.TimeUtils
import java.time.LocalDate
import java.time.ZonedDateTime

/** One employee-day, derived purely from server-stamped punches. */
data class DaySummary(
    val uid: String,
    val name: String,
    val ymd: Long,
    val checkIn: ZonedDateTime?,
    val checkOut: ZonedDateTime?,
    val lateMin: Long,
    val earlyLeaveMin: Long,
    val workedMin: Long,
    val manual: Boolean,
    val remote: Boolean,
)

enum class DayStatus { PRESENT, LATE, ABSENT, LEAVE, WEEKEND, NOT_YET }

data class MonthTotals(
    val presentDays: Int,
    val lateDays: Int,
    val absentDays: Int,
    val leaveDays: Int,
    val lateMin: Long,
    val earlyLeaveMin: Long,
    val workedMin: Long,
)

object Reports {

    fun summarize(records: List<Attendance>, shiftOf: (String) -> Shift, tz: Long): List<DaySummary> =
        records.groupBy { it.uid to it.ymd }.map { (key, recs) ->
            val inRec = recs.firstOrNull { it.type == PunchType.IN }
            val outRec = recs.firstOrNull { it.type == PunchType.OUT }
            val shift = shiftOf(key.first)
            val ci = inRec?.at?.let { TimeUtils.toLocal(it, tz) }
            val co = outRec?.at?.let { TimeUtils.toLocal(it, tz) }
            DaySummary(
                uid = key.first,
                name = (inRec ?: outRec)?.name.orEmpty(),
                ymd = key.second,
                checkIn = ci,
                checkOut = co,
                lateMin = ci?.let { TimeUtils.lateMinutes(it, shift.start, shift.graceMin) } ?: 0,
                earlyLeaveMin = co?.let { TimeUtils.earlyLeaveMinutes(it, shift.end) } ?: 0,
                workedMin = if (ci != null && co != null) java.time.Duration.between(ci, co).toMinutes().coerceAtLeast(0) else 0,
                manual = recs.any { it.manual },
                remote = recs.any { it.remote },
            )
        }.sortedByDescending { it.ymd }

    fun shiftResolver(members: List<Member>, branches: List<Branch>): (String) -> Shift {
        val branchShift = branches.associate { it.id to it.shift }
        val memberBranch = members.associate { it.uid to it.branchId }
        return { uid -> branchShift[memberBranch[uid]] ?: Shift() }
    }

    fun onLeave(uid: String, ymd: Long, requests: List<EmployeeRequest>): Boolean = requests.any {
        it.uid == uid && it.status == RequestStatus.APPROVED && it.type == RequestType.LEAVE &&
            ymd in it.fromYmd..it.toYmd
    }

    fun isWeekend(date: LocalDate, shift: Shift) = shift.weekendDays.contains(date.dayOfWeek.value.toLong())

    fun status(
        uid: String, date: LocalDate, summary: DaySummary?, shift: Shift, requests: List<EmployeeRequest>, today: LocalDate,
    ): DayStatus {
        val ymd = TimeUtils.ymd(date)
        return when {
            summary?.checkIn != null -> if (summary.lateMin > 0) DayStatus.LATE else DayStatus.PRESENT
            onLeave(uid, ymd, requests) -> DayStatus.LEAVE
            isWeekend(date, shift) -> DayStatus.WEEKEND
            date.isAfter(today) -> DayStatus.NOT_YET
            date == today -> DayStatus.NOT_YET
            else -> DayStatus.ABSENT
        }
    }

    /** Totals for one employee over a month (up to today). */
    fun monthTotals(
        uid: String, ym: Long, summaries: List<DaySummary>, shift: Shift, requests: List<EmployeeRequest>, today: LocalDate,
    ): MonthTotals {
        val first = TimeUtils.monthStart(ym)
        val byDay = summaries.filter { it.uid == uid }.associateBy { it.ymd }
        var present = 0; var late = 0; var absent = 0; var leave = 0
        var d = first
        while (d.monthValue == first.monthValue && !d.isAfter(today)) {
            when (status(uid, d, byDay[TimeUtils.ymd(d)], shift, requests, today)) {
                DayStatus.PRESENT -> present++
                DayStatus.LATE -> { present++; late++ }
                DayStatus.ABSENT -> absent++
                DayStatus.LEAVE -> leave++
                else -> {}
            }
            d = d.plusDays(1)
        }
        val mine = byDay.values
        return MonthTotals(
            present, late, absent, leave,
            mine.sumOf { it.lateMin }, mine.sumOf { it.earlyLeaveMin }, mine.sumOf { it.workedMin },
        )
    }
}
