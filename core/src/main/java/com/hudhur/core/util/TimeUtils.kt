package com.hudhur.core.util

import com.google.firebase.Timestamp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * All attendance math uses the company's fixed UTC offset (Company.tzOffsetMin), the same
 * value the Firestore security rules use, so the app and the server always agree on "today".
 */
object TimeUtils {

    fun zone(tzOffsetMin: Long): ZoneOffset = ZoneOffset.ofTotalSeconds((tzOffsetMin * 60).toInt())

    fun localNow(tzOffsetMin: Long, serverSkewMs: Long = 0): ZonedDateTime =
        Instant.ofEpochMilli(System.currentTimeMillis() + serverSkewMs).atZone(zone(tzOffsetMin))

    fun toLocal(ts: Timestamp, tzOffsetMin: Long): ZonedDateTime =
        Instant.ofEpochMilli(ts.toDate().time).atZone(zone(tzOffsetMin))

    fun ymd(date: LocalDate): Long = date.year * 10000L + date.monthValue * 100L + date.dayOfMonth
    fun ym(date: LocalDate): Long = date.year * 100L + date.monthValue

    fun dateOf(ymd: Long): LocalDate =
        LocalDate.of((ymd / 10000).toInt(), ((ymd / 100) % 100).toInt(), (ymd % 100).toInt())

    fun monthStart(ym: Long): LocalDate = LocalDate.of((ym / 100).toInt(), (ym % 100).toInt(), 1)

    fun parseHm(hm: String): LocalTime = runCatching { LocalTime.parse(hm) }.getOrDefault(LocalTime.of(8, 0))

    /** Minutes late after grace; 0 if on time. */
    fun lateMinutes(checkIn: ZonedDateTime, shiftStart: String, graceMin: Long): Long {
        val start = checkIn.toLocalDate().atTime(parseHm(shiftStart)).atZone(checkIn.zone)
        val diff = java.time.Duration.between(start, checkIn).toMinutes()
        return if (diff > graceMin) diff else 0
    }

    /** Minutes left before shift end; 0 if not early. */
    fun earlyLeaveMinutes(checkOut: ZonedDateTime, shiftEnd: String): Long {
        val end = checkOut.toLocalDate().atTime(parseHm(shiftEnd)).atZone(checkOut.zone)
        val diff = java.time.Duration.between(checkOut, end).toMinutes()
        return if (diff > 0) diff else 0
    }

    private val timeFmt = DateTimeFormatter.ofPattern("hh:mm a", Locale.getDefault())
    private val dateFmt = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.getDefault())
    private val monthFmt = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())

    fun fmtTime(t: ZonedDateTime): String = t.format(timeFmt)
    fun fmtDate(d: LocalDate): String = d.format(dateFmt)
    fun fmtMonth(d: LocalDate): String = d.format(monthFmt)
    fun fmtTs(ts: Timestamp?, tz: Long): String = ts?.let { fmtTime(toLocal(it, tz)) } ?: "--"
    fun fmtDuration(minutes: Long): String = "%d:%02d".format(minutes / 60, minutes % 60)

    fun daysUntil(ts: Timestamp?): Long {
        if (ts == null) return 0
        return java.util.concurrent.TimeUnit.MILLISECONDS.toDays(ts.toDate().time - System.currentTimeMillis())
    }
}
