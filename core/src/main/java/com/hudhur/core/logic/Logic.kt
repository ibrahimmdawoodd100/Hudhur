package com.hudhur.core.logic

import com.hudhur.core.data.Node
import com.hudhur.core.data.asNode
import com.hudhur.core.data.b
import com.hudhur.core.data.children
import com.hudhur.core.data.d
import com.hudhur.core.data.has
import com.hudhur.core.data.l
import com.hudhur.core.data.n
import com.hudhur.core.data.s
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Time helpers — identical behaviour to the old apps (device local time + server offset). */
object T {
    var serverOffsetMs = 0L
    val zone: ZoneId get() = ZoneId.systemDefault()
    private val ar = Locale("ar")

    fun now(): ZonedDateTime = ZonedDateTime.ofInstant(Instant.ofEpochMilli(System.currentTimeMillis() + serverOffsetMs), zone)
    fun nowMs() = System.currentTimeMillis() + serverOffsetMs

    /** "YYYY-MM-DD" in local time (localDateStr). */
    fun dateStr(t: ZonedDateTime = now()): String = t.toLocalDate().toString()
    fun dateStr(d: LocalDate): String = d.toString()
    fun parseIso(iso: String?): ZonedDateTime? =
        if (iso.isNullOrBlank()) null else runCatching { ZonedDateTime.ofInstant(Instant.parse(iso), zone) }.getOrNull()
    fun iso(t: ZonedDateTime = now()): String = t.toInstant().toString()

    fun mins(hhmm: String?): Int {
        val p = (hhmm ?: "00:00").ifBlank { "00:00" }.split(":")
        return (p.getOrNull(0)?.toIntOrNull() ?: 0) * 60 + (p.getOrNull(1)?.toIntOrNull() ?: 0)
    }
    fun nowMins(t: ZonedDateTime = now()) = t.hour * 60 + t.minute

    /** "8:05 ص" (toArabicTime12). */
    fun ar12(hhmm: String?): String {
        if (hhmm.isNullOrBlank()) return "--"
        val m = mins(hhmm); val h = m / 60
        return "${if (h % 12 == 0) 12 else h % 12}:${"%02d".format(m % 60)} ${if (h >= 12) "م" else "ص"}"
    }

    /** ISO timestamp → "08:05 ص" (format12). */
    fun f12(iso: String?): String {
        val t = parseIso(iso) ?: return "--"
        return "${"%02d".format(if (t.hour % 12 == 0) 12 else t.hour % 12)}:${"%02d".format(t.minute)} ${if (t.hour >= 12) "م" else "ص"}"
    }

    fun dateTime(iso: String?): String = parseIso(iso)?.let { "${dateStr(it)} ${f12(iso)}" } ?: ""
    fun dateTimeMs(ms: Long): String = if (ms <= 0) "" else ZonedDateTime.ofInstant(Instant.ofEpochMilli(ms), zone).let { "${dateStr(it)} ${f12(it.toInstant().toString())}" }
    fun dateMs(ms: Long): String = if (ms <= 0) "--" else dateStr(ZonedDateTime.ofInstant(Instant.ofEpochMilli(ms), zone))

    fun longDate(t: ZonedDateTime = now()): String =
        "${t.dayOfWeek.getDisplayName(TextStyle.FULL, ar)}، ${t.dayOfMonth} ${t.month.getDisplayName(TextStyle.FULL, ar)} ${t.year}"
    fun shortDay(d: LocalDate): String =
        "${d.dayOfWeek.getDisplayName(TextStyle.SHORT, ar)} ${d.dayOfMonth} ${d.month.getDisplayName(TextStyle.SHORT, ar)} ${d.year}"
    fun clock(t: ZonedDateTime = now()): String = t.format(DateTimeFormatter.ofPattern("HH:mm:ss"))

    fun dates(from: String, to: String): List<String> {
        val out = mutableListOf<String>()
        var c = runCatching { LocalDate.parse(from) }.getOrNull() ?: return out
        val e = runCatching { LocalDate.parse(to) }.getOrNull() ?: return out
        while (!c.isAfter(e)) { out += c.toString(); c = c.plusDays(1) }
        return out
    }

    fun fmtMins(m: Long): String {
        if (m <= 0) return "—"
        val h = m / 60; val mn = m % 60
        return if (h > 0) (if (mn > 0) "$h س $mn د" else "$h س") else "$mn د"
    }
}

data class Window(val from: String, val to: String)
data class Schedule(val checkIn: Window, val checkOut: Window)

object Sched {
    private fun win(n: Node, def: Window) = if (n.has("from") || n.has("to")) Window(n.s("from"), n.s("to")) else def

    /** Priority: per-employee schedule > branch schedule > company settings > 08-09 / 16-17. */
    fun forEmployee(emp: Node, branchSchedule: Node?, settings: Node?): Schedule {
        val es = emp.n("schedule")
        if (es.n("checkIn").isNotEmpty() && es.n("checkOut").isNotEmpty())
            return Schedule(win(es.n("checkIn"), Window("08:00", "09:00")), win(es.n("checkOut"), Window("16:00", "17:00")))
        val ws = branchSchedule ?: emptyMap()
        if (ws.n("checkIn").isNotEmpty() && ws.n("checkOut").isNotEmpty())
            return Schedule(win(ws.n("checkIn"), Window("08:00", "09:00")), win(ws.n("checkOut"), Window("16:00", "17:00")))
        val s = settings ?: emptyMap()
        return Schedule(
            if (s.n("checkIn").isNotEmpty()) win(s.n("checkIn"), Window("08:00", "09:00")) else Window("08:00", "09:00"),
            if (s.n("checkOut").isNotEmpty()) win(s.n("checkOut"), Window("16:00", "17:00")) else Window("16:00", "17:00"),
        )
    }

    fun open(w: Window, nm: Int) = nm >= T.mins(w.from) && nm <= T.mins(w.to)
}

object Holidays {
    /** Friday, or a company holiday that is active. */
    fun isHoliday(date: String, settings: Node?): Boolean {
        if (runCatching { LocalDate.parse(date).dayOfWeek == DayOfWeek.FRIDAY }.getOrDefault(false)) return true
        return settings?.n("holidays")?.children()?.any { (_, h) -> h.s("date") == date && h.b("active") != false } == true
    }

    fun name(date: String, settings: Node?): String {
        if (runCatching { LocalDate.parse(date).dayOfWeek == DayOfWeek.FRIDAY }.getOrDefault(false)) return "الجمعة"
        return settings?.n("holidays")?.children()?.firstOrNull { (_, h) -> h.s("date") == date }?.second?.s("name")?.ifBlank { null } ?: "عطلة"
    }
}

data class GeoResult(val enforced: Boolean, val inside: Boolean, val message: String?)

object GeoZone {
    fun distanceM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1); val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2) * sin(dLng / 2)
        return r * 2 * atan2(sqrt(a), sqrt(1 - a))
    }

    fun branchZoneActive(z: Node?) = z != null && z.d("lat") != null && z.b("enabled") != false
    fun companyZoneActive(settings: Node?) = settings?.n("geoZone")?.b("enabled") == true
    fun enforced(branchZone: Node?, settings: Node?) = branchZoneActive(branchZone) || companyZoneActive(settings)

    /** checkGeoZone(): branch zone first, else any company zone; accuracy buffer capped at 150 m. */
    fun check(lat: Double?, lng: Double?, accuracy: Double?, branchZone: Node?, settings: Node?, branchName: String): GeoResult {
        val hasW = branchZoneActive(branchZone); val hasC = companyZoneActive(settings)
        if (!hasW && !hasC) return GeoResult(false, true, null)
        if (lat == null || lng == null) return GeoResult(true, false, "لم يتم تحديد موقعك — لا يمكن البصمة حتى يتم تحديد الموقع")
        val buf = min(accuracy ?: 0.0, 150.0)
        if (hasW) {
            val z = branchZone!!
            val r = (z.d("radius") ?: 300.0).takeIf { it > 0 } ?: 300.0
            val dist = distanceM(lat, lng, z.d("lat")!!, z.d("lng") ?: 0.0)
            return if (dist <= r + buf) GeoResult(true, true, null)
            else GeoResult(true, false, "أنت خارج نطاق ${branchName.ifBlank { "الفرع" }} بمقدار ${(dist - r - buf).roundToInt()} متر تقريبًا — لا يمكن تسجيل البصمة من هنا")
        }
        val gz = settings!!.n("geoZone")
        val zones = zones(gz)
        var minOver: Int? = null
        for (z in zones) {
            val zl = z.d("lat") ?: continue; val zg = z.d("lng") ?: continue
            if (zl == 0.0 || zg == 0.0) continue
            val r = (z.d("radius") ?: 200.0).takeIf { it > 0 } ?: 200.0
            val dist = distanceM(lat, lng, zl, zg)
            if (dist <= r + buf) return GeoResult(true, true, null)
            val over = (dist - r - buf).roundToInt()
            if (minOver == null || over < minOver) minOver = over
        }
        return GeoResult(true, false, "أنت خارج نطاق الموقع المسموح به بمقدار ${minOver ?: 0} متر تقريبًا — لا يمكن تسجيل البصمة من هنا")
    }

    /** settings.geoZone.zones (array or keyed map) or the legacy single lat/lng. */
    fun zones(gz: Node): List<Node> {
        val raw = gz["zones"]
        val list = when (raw) {
            is List<*> -> raw.map { it.asNode() }
            is Map<*, *> -> raw.values.map { it.asNode() }
            else -> emptyList()
        }.filter { it.isNotEmpty() }
        if (list.isNotEmpty()) return list
        return if (gz.d("lat") != null) listOf(mapOf("lat" to gz["lat"], "lng" to gz["lng"], "radius" to (gz["radius"] ?: 200), "name" to "النطاق الرئيسي")) else emptyList()
    }
}

/** today/{eid} entry, ignored when it belongs to another day. */
fun Node.forToday(today: String): Node = if (has("dateKey") && s("dateKey") != today) emptyMap() else this

val LEAVE_TYPES = linkedMapOf(
    "paid" to "💚 إجازة مدفوعة الأجر",
    "unpaid" to "🔴 إجازة غير مدفوعة الأجر",
    "sick" to "🏥 إجازة مرضية",
    "emergency" to "🚨 إجازة طارئة",
    "partial" to "⏱ زمنية (ساعات)",
)
val LEAVE_SHORT = mapOf("paid" to "💚 مدفوعة", "unpaid" to "🔴 غير مدفوعة", "sick" to "🏥 مرضية", "emergency" to "🚨 طارئة", "partial" to "⏱ زمنية")
val LEAVE_MGR = mapOf("paid" to "💵 مدفوعة", "unpaid" to "🚫 غير مدفوعة", "sick" to "🏥 مرضية", "emergency" to "🚨 طارئة", "partial" to "⏱ زمنية (ساعات)")
val REPORT_LEAVE = mapOf("paid" to "🌴 مدفوعة", "unpaid" to "🔴 غير مدفوعة", "sick" to "🏥 مرضية", "emergency" to "🚨 طارئة", "partial" to "⏱ زمنية")
val EXCUSE_TYPES = linkedMapOf(
    "no_checkin" to "❌ لم أسجل حضوراً",
    "no_checkout" to "🚪 سجلت حضوراً ولم أسجل انصرافاً",
    "no_both" to "⚠️ لم أسجل الحضور ولا الانصراف",
)
val EXCUSE_TYPES_MGR = mapOf("no_checkin" to "❌ لم يسجل حضوراً", "no_checkout" to "🚪 لم يسجل انصرافاً", "no_both" to "⚠️ لم يسجل الحضور ولا الانصراف")

fun max0(v: Int) = max(0, v)
