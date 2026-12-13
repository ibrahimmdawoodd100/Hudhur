package com.hudhur.employee

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import com.google.firebase.FirebaseApp
import com.google.firebase.database.DatabaseReference
import com.hudhur.core.data.AppError
import com.hudhur.core.data.Fb
import com.hudhur.core.data.Node
import com.hudhur.core.data.SERVER_TS
import com.hudhur.core.data.Store
import com.hudhur.core.data.add
import com.hudhur.core.data.asNode
import com.hudhur.core.data.b
import com.hudhur.core.data.children
import com.hudhur.core.data.has
import com.hudhur.core.data.l
import com.hudhur.core.data.list
import com.hudhur.core.data.n
import com.hudhur.core.data.node
import com.hudhur.core.data.patch
import com.hudhur.core.data.read
import com.hudhur.core.data.s
import com.hudhur.core.logic.GeoZone
import com.hudhur.core.logic.Holidays
import com.hudhur.core.logic.Sched
import com.hudhur.core.logic.Schedule
import com.hudhur.core.logic.T
import com.hudhur.core.logic.forToday
import com.hudhur.core.util.BioError
import com.hudhur.core.util.BioKey
import com.hudhur.core.util.Device
import com.hudhur.core.util.LocationHelper
import com.hudhur.core.util.Places
import kotlin.math.max

/** Signed-in employee: the old globals COMPANY_ID / EMP / SETTINGS / GPS_DATA ... */
class EmpModel(val ctx: Context, val app: FirebaseApp, val cid: String, val eid: String) {
    val db = Fb.db(app)
    val store = Store(ctx)
    fun ref(p: String): DatabaseReference = db.getReference("companies/$cid/$p")
    val alias get() = "basma_emp_${cid}_$eid"

    var info by mutableStateOf<Node>(emptyMap())
    var emp by mutableStateOf<Node>(emptyMap())
    var settings by mutableStateOf<Node>(emptyMap())
    var whGeo by mutableStateOf<Node?>(null)
    var whSchedule by mutableStateOf<Node?>(null)
    var today by mutableStateOf<Node>(emptyMap())
    var onLeave by mutableStateOf(false)
    var partialLeaveToday by mutableStateOf<Node?>(null)
    var activeMission by mutableStateOf<Pair<String, Node>?>(null)
    var unread by mutableIntStateOf(0)
    var reBio by mutableStateOf(false)
    var loaded by mutableStateOf(false)

    // GPS_DATA + GEO_ZONE_OK (null = still locating)
    var gpsState by mutableStateOf("loading") // loading | ok | err
    var gpsText by mutableStateOf("جاري تحديد الموقع...")
    var lat by mutableStateOf<Double?>(null)
    var lng by mutableStateOf<Double?>(null)
    var accuracy by mutableStateOf<Double?>(null)
    var placeName by mutableStateOf<String?>(null)
    var mock by mutableStateOf(false)
    var geoOk by mutableStateOf<Boolean?>(null)
    var geoMsg by mutableStateOf<String?>(null)
    var bioBusy by mutableStateOf(false)

    val name get() = emp.s("name")
    val warehouseId get() = emp.s("warehouseId")
    val warehouseName get() = emp.s("warehouseName")
    fun schedule(): Schedule = Sched.forEmployee(emp, whSchedule, settings)
    val geoEnforced get() = GeoZone.enforced(whGeo, settings)

    suspend fun syncOffset() {
        runCatching { T.serverOffsetMs = (db.getReference(".info/serverTimeOffset").read(5000).value as? Number)?.toLong() ?: 0L }
    }

    suspend fun loadInfo() { info = ref("info").node() }

    /** checkSubscriptionBlocked() → (icon, title, msg) or null. */
    fun blocked(): Triple<String, String, String>? {
        if (info.s("status") == "suspended") return Triple("⛔", "الاشتراك موقوف مؤقتًا", "تم إيقاف اشتراك شركتك مؤقتًا. يرجى التواصل مع مديرك.")
        val exp = info.l("expiresAt")
        if (exp > 0 && exp < System.currentTimeMillis()) return Triple("⏰", "انتهت صلاحية الاشتراك", "انتهت مدة اشتراك شركتك. يرجى التواصل مع مديرك للتجديد.")
        return null
    }

    /** loadWinStatus() data part. */
    suspend fun refresh() {
        val todayStr = T.dateStr()
        settings = ref("settings").node()
        emp = ref("employees/$eid").node()
        if (warehouseId.isNotBlank()) {
            runCatching {
                whGeo = ref("warehouses/$warehouseId/geoZone").node().ifEmpty { null }
                whSchedule = ref("warehouses/$warehouseId/schedule").node().ifEmpty { null }
            }.onFailure { whGeo = null; whSchedule = null }
        }
        var leave = false; var partial: Node? = null
        ref("leaves").orderByChild("empId").equalTo(eid).list().forEach { (_, l) ->
            if (l.s("date") != todayStr || l.s("status") != "approved") return@forEach
            if (l.b("isPartial") == true) partial = l else leave = true
        }
        onLeave = leave; partialLeaveToday = partial
        today = ref("today/$eid").node().forToday(todayStr)
        checkActiveMissions()
        loaded = true
    }

    suspend fun checkActiveMissions() {
        runCatching {
            val todayStr = T.dateStr()
            activeMission = ref("missions").orderByChild("empId").equalTo(eid).list()
                .lastOrNull { (_, m) -> (m.s("status") == "assigned" || m.s("status") == "started") && m.s("date") == todayStr }
            // an active started mission allows the fingerprint from the mission location
            if (activeMission?.second?.s("status") == "started") geoOk = true
        }
    }

    // ── GPS (getGPS + checkGeoZone) ─────────────────────────────────────
    suspend fun locate() {
        gpsState = "loading"; gpsText = "جاري تحديد الموقع..."
        lat = null; lng = null; placeName = null; accuracy = null; geoOk = null; mock = false
        if (!LocationHelper.hasPermission(ctx)) {
            gpsState = "err"; gpsText = "تعذّر تحديد الموقع — اسمح بالوصول للموقع ثم اضغط ↻"; geoOk = false; checkGeo(); return
        }
        val fix = LocationHelper.currentFix(ctx, 15_000)
        if (fix == null) {
            gpsState = "err"; gpsText = "تعذّر تحديد الموقع — اضغط ↻ للمحاولة"; geoOk = false; checkGeo(); return
        }
        lat = fix.lat; lng = fix.lng; accuracy = fix.accuracyM; mock = fix.mock
        gpsState = "ok"; gpsText = "جاري تحديد اسم الموقع..."
        placeName = Places.name(ctx, fix.lat, fix.lng)
        gpsText = placeName!!
        checkGeo()
    }

    fun checkGeo() {
        if (!geoEnforced) { geoOk = true; geoMsg = null; return }
        if (mock) { geoOk = false; geoMsg = "تم اكتشاف تطبيق موقع وهمي على الجهاز — أوقفه ثم اضغط ↻"; return }
        val r = GeoZone.check(lat, lng, accuracy, whGeo, settings, warehouseName)
        geoOk = r.inside; geoMsg = r.message
        if (activeMission?.second?.s("status") == "started") { geoOk = true; geoMsg = null }
    }

    // ── fingerprint (verifyBio) ─────────────────────────────────────────
    suspend fun verifyBio(a: FragmentActivity) {
        if (bioBusy) throw BioError("AlreadyPending", "يوجد طلب بصمة قيد التنفيذ - انتظر...")
        val local = BioKey.credIdOf(alias) ?: throw BioError("NotAllowedError", "لا يوجد معرف بصمة - اضغط إعادة تسجيل البصمة")
        if (!BioKey.available(a)) throw BioError("NotSupported", BioKey.statusMessage(a) ?: "الجهاز لا يدعم بصمة النظام أو البصمة غير مفعلة")
        val e = runCatching { ref("employees/$eid").node() }.getOrNull()
        if (e != null && e.isNotEmpty()) {
            if (e.has("deviceFingerprint") && e.s("deviceFingerprint") != Device.fingerprint(ctx))
                throw BioError("DeviceReplaced", "تم استبدال جهازك — سجّل الدخول من جديد")
            if (e.has("credId") && e.s("credId") != local) throw BioError("CredMismatch", "معرف البصمة في السيرفر مختلف - أعد التسجيل")
        }
        bioBusy = true
        try { BioKey.verify(a, alias) } finally { bioBusy = false }
    }

    /** doReBioReg(): a new key on this same phone. */
    suspend fun reRegisterBio(a: FragmentActivity) {
        val cred = BioKey.create(alias)
        BioKey.verify(a, alias, "تأكيد تسجيل البصمة")
        ref("employees/$eid").patch(mapOf("credId" to cred))
        store["ap_cred_$eid"] = cred
        reBio = false
    }

    private suspend fun adminNotify(type: String, message: String) {
        ref("notifications/admin").add(mapOf("type" to type, "empId" to eid, "empName" to name, "message" to message, "timestamp" to T.iso(), "read" to false))
    }

    // ── check-in / check-out (recBio) ───────────────────────────────────
    suspend fun recBio(a: FragmentActivity, type: String): String {
        if (Holidays.isHoliday(T.dateStr(), settings)) throw AppError("اليوم عطلة — لا يمكن التسجيل")
        if (geoEnforced && geoOk == false) throw AppError("أنت خارج نطاق الموقع المسموح به")
        if (geoEnforced && geoOk == null) throw AppError("جاري تحديد موقعك — انتظر لحظة")
        settings = ref("settings").node()
        val fresh = ref("employees/$eid").node()
        emp = fresh
        syncOffset()
        val now = T.now(); val todayKey = T.dateStr(now)
        val raw = ref("today/$eid").node()
        val stale = raw.has("dateKey") && raw.s("dateKey") != todayKey
        val td = if (stale) emptyMap() else raw
        val sc = schedule(); val nm = T.nowMins(now)
        if (type == "in" && !Sched.open(sc.checkIn, nm)) throw AppError("ليس وقت تسجيل الحضور حالياً")
        if (type == "out" && !Sched.open(sc.checkOut, nm)) throw AppError("ليس وقت تسجيل الانصراف حالياً")
        if (fresh.isEmpty() || fresh.s("status") != "approved") throw AppError("حسابك غير مفعّل")
        if (type == "in" && td.has("checkIn")) throw AppError("سجّلت حضورك مسبقاً اليوم")
        if (type == "out" && !td.has("checkIn") && td.b("excuseCheckout") != true) throw AppError("يجب تسجيل حضورك أولاً قبل تسجيل الانصراف")
        if (type == "out" && td.has("checkOut")) throw AppError("سجّلت انصرافك مسبقاً اليوم")

        verifyBio(a)

        val isoNow = T.iso(T.now())
        val delay = if (type == "in") max(0, nm - T.mins(sc.checkIn.from)) else 0
        ref("records").add(mapOf(
            "empId" to eid, "empName" to name, "type" to type, "timestamp" to isoNow, "ts" to SERVER_TS,
            "lat" to lat, "lng" to lng, "locationName" to (placeName ?: ""), "locStatus" to "pending",
            "warehouseId" to warehouseId, "warehouseName" to warehouseName, "delayMins" to delay,
        ))
        val up = mutableMapOf<String, Any?>("dateKey" to todayKey, "empId" to eid, "empName" to name, "warehouseId" to warehouseId, "warehouseName" to warehouseName)
        if (stale) listOf("checkIn", "inTs", "checkOut", "outTs", "excuseCheckout", "status", "leaveDate", "delayMins", "locationName", "lat", "lng").forEach { up[it] = null }
        if (type == "in") { up["checkIn"] = isoNow; up["inTs"] = SERVER_TS; up["locationName"] = placeName ?: ""; up["delayMins"] = delay; up["lat"] = lat; up["lng"] = lng }
        else { up["checkOut"] = isoNow; up["outTs"] = SERVER_TS }
        ref("today/$eid").patch(up)
        adminNotify(if (type == "in") "checkin" else "checkout",
            "$name سجّل ${if (type == "in") "حضوره" else "انصرافه"} الساعة ${T.f12(isoNow)}${if (type == "in" && delay > 0) " (تأخير $delay د)" else ""}")
        refresh()
        return if (type == "in") "✅ تم تسجيل الحضور" else "🚪 تم تسجيل الانصراف"
    }

    // ── missions ────────────────────────────────────────────────────────
    suspend fun mission(a: FragmentActivity, key: String, start: Boolean): String {
        verifyBio(a)
        val now = T.iso()
        ref("missions/$key").patch(if (start) mapOf("status" to "started", "startedAt" to now) else mapOf("status" to "completed", "completedAt" to now))
        ref("records").add(mapOf(
            "empId" to eid, "empName" to name, "type" to if (start) "mission_start" else "mission_end", "timestamp" to now, "ts" to SERVER_TS,
            "lat" to lat, "lng" to lng, "locationName" to (placeName ?: ""), "locStatus" to "approved",
            "warehouseId" to warehouseId, "warehouseName" to warehouseName, "missionKey" to key, "delayMins" to 0,
        ))
        adminNotify(if (start) "mission_start" else "mission_end",
            if (start) "📋 $name بدأ الزمنية الساعة ${T.f12(now)}" else "⏹ $name أنهى الزمنية الساعة ${T.f12(now)}")
        if (start) { geoOk = true; geoMsg = null }
        checkActiveMissions()
        return if (start) "▶️ تم تسجيل بدء الزمنية بالبصمة" else "⏹ تم تسجيل إنهاء الزمنية بالبصمة"
    }

    // ── excuses ─────────────────────────────────────────────────────────
    suspend fun submitExcuse(type: String, reason: String) {
        ref("excuses").add(mapOf(
            "empId" to eid, "empName" to name, "warehouseId" to warehouseId, "warehouseName" to warehouseName,
            "type" to type, "reason" to reason, "date" to T.dateStr(), "status" to "pending", "createdAt" to System.currentTimeMillis(),
        ))
        adminNotify("excuse_new", "📝 $name أرسل عذراً")
    }

    // ── leaves ──────────────────────────────────────────────────────────
    suspend fun submitLeave(date: String, reason: String, leaveType: String, fromTime: String, toTime: String) {
        if (date.isBlank()) throw AppError("اختر تاريخ الإجازة")
        if (reason.isBlank()) throw AppError("اكتب سبب الإجازة")
        val isPartial = leaveType == "partial"
        if (isPartial) {
            if (fromTime.isBlank() || toTime.isBlank()) throw AppError("حدد وقت البداية والنهاية للإجازة الزمنية")
            if (fromTime >= toTime) throw AppError("وقت البداية يجب أن يكون قبل وقت النهاية")
            if (date == T.dateStr()) {
                val td = ref("today/$eid").node().forToday(T.dateStr())
                if (!td.has("checkIn")) throw AppError("يجب تسجيل حضورك اليوم أولاً قبل طلب إجازة زمنية")
            }
        } else {
            val dup = ref("leaves").orderByChild("empId").equalTo(eid).list().any { (_, l) -> l.s("date") == date && l.s("leaveType") != "partial" }
            if (dup) throw AppError("لديك طلب إجازة بهذا التاريخ مسبقاً")
        }
        val rec = mutableMapOf<String, Any?>(
            "empId" to eid, "empName" to name, "warehouseId" to warehouseId, "warehouseName" to warehouseName,
            "date" to date, "reason" to reason, "leaveType" to leaveType, "status" to "pending",
            "isPartial" to isPartial, "createdAt" to T.nowMs(),
        )
        if (isPartial) { rec["fromTime"] = fromTime; rec["toTime"] = toTime }
        ref("leaves").add(rec)
        val label = mapOf("paid" to "مدفوعة", "unpaid" to "غير مدفوعة", "sick" to "مرضية", "emergency" to "طارئة", "partial" to "زمنية")
        adminNotify("leave_new", "🌴 $name طلب إجازة ${label[leaveType] ?: ""} بتاريخ $date${if (isPartial) " ($fromTime — $toTime)" else ""}")
    }

    /** recPartialLeave(): departure / return fingerprint. */
    suspend fun recPartial(a: FragmentActivity, type: String): String {
        val key = T.dateStr()
        val td = ref("today/$eid").node()
        if ((td.has("dateKey") && td.s("dateKey") != key) || !td.has("checkIn")) throw AppError("يجب تسجيل حضورك اليوم أولاً قبل استخدام الإجازة الزمنية")
        if (geoEnforced && geoOk == false) throw AppError("أنت خارج نطاق موقع العمل")
        if (geoEnforced && geoOk == null) throw AppError("جاري تحديد موقعك — انتظر لحظة")
        verifyBio(a)
        val field = if (type == "departure") "departureAt" else "returnAt"
        ref("partialLeaveRecords/$eid/$key").patch(mapOf(field to T.iso(), "empId" to eid, "empName" to name, "date" to key))
        return if (type == "departure") "✅ تم تسجيل بصمة المغادرة" else "✅ تم تسجيل بصمة العودة"
    }

    suspend fun markRead(notifs: List<Pair<String, Node>>) {
        val up = notifs.filter { it.second.b("read") != true }.associate { it.first + "/read" to true }
        if (up.isNotEmpty()) runCatching { ref("notifications/$eid").patch(up) }
    }

    fun keepSynced() {
        listOf("employees/$eid", "settings", "warehouses", "today/$eid", "notifications/$eid", "todayPartialLeave/$eid", "info").forEach { runCatching { ref(it).keepSynced(true) } }
    }

    companion object {
        fun unreadOf(v: Any?): Int = v.asNode().children().count { it.second.b("read") != true }
        fun todayN(n: Node) = n
    }
}

/** Partial-leave departure/return gate (renderPartialCard). */
data class PartialCard(val show: Boolean, val needCheckIn: Boolean = false, val title: String = "", val msg: String = "", val warn: Boolean = false,
                       val depActive: Boolean = false, val depDone: Boolean = false, val retActive: Boolean = false, val retDone: Boolean = false, val geoMsg: String? = null)

fun partialCard(pl: Node?, plR: Node, checkedIn: Boolean, geoEnforced: Boolean, geoOk: Boolean?): PartialCard {
    val todayStr = T.dateStr()
    if (pl == null || pl.s("date") != todayStr || pl.s("status") != "approved" || !pl.has("fromTime") || !pl.has("toTime")) return PartialCard(false)
    if (!checkedIn) return PartialCard(true, needCheckIn = true)
    val nm = T.nowMins(); val from = T.mins(pl.s("fromTime")); val to = T.mins(pl.s("toTime"))
    val before = nm < from; val during = nm in from..to; val after = nm > to
    val hasDep = plR.has("departureAt"); val hasRet = plR.has("returnAt")
    val geoBlocked = geoEnforced && geoOk == false; val geoPending = geoEnforced && geoOk == null
    val (msg, warn) = when {
        before -> (if (hasDep) "✅ تم تسجيل مغادرتك — بانتظار انتهاء الإجازة ${pl.s("toTime")}" else "⏳ بصّم مغادرتك قبل الإجازة — تبدأ ${pl.s("fromTime")}") to false
        during -> "⏱ أنت في إجازتك الزمنية الآن (${pl.s("fromTime")} — ${pl.s("toTime")})" to true
        else -> (if (hasRet) "✅ اكتملت الإجازة الزمنية — تم تسجيل المغادرة والعودة" else "⏳ بصّم عودتك — انتهت الإجازة ${pl.s("toTime")}") to !hasRet
    }
    return PartialCard(
        true, false, "⏱ إجازة زمنية مُعتمدة اليوم — ${pl.s("fromTime")} إلى ${pl.s("toTime")}", msg, warn,
        depActive = before && !hasDep && !geoBlocked && !geoPending, depDone = hasDep,
        retActive = after && !hasRet && !geoBlocked && !geoPending, retDone = hasRet,
        geoMsg = when { geoBlocked -> "📍 أنت خارج نطاق موقع العمل — لا يمكن تسجيل البصمة"; geoPending -> "📡 جاري تحديد موقعك..."; else -> null },
    )
}

/** The fingerprint card state (loadWinStatus UI part). */
data class WinState(val msg: String, val cls: String, val ciEnabled: Boolean, val coEnabled: Boolean, val status: String, val statusColor: String,
                    val leave: Boolean = false, val holiday: String? = null)

fun winState(m: EmpModel): WinState {
    if (m.onLeave) return WinState("", "", false, false, "في إجازة", "purple", leave = true)
    val now = T.now()
    if (Holidays.isHoliday(T.dateStr(now), m.settings)) return WinState("", "", false, false, "عطلة", "gray", holiday = Holidays.name(T.dateStr(now), m.settings))
    val td = m.today
    val sc = m.schedule(); val ci = sc.checkIn; val co = sc.checkOut
    val nm = T.nowMins(now)
    val inOpen = Sched.open(ci, nm); val outOpen = Sched.open(co, nm)
    val hasIn = td.has("checkIn"); val hasOut = td.has("checkOut")
    var msg = ""; var cls = ""; var ciE = false; var coE = false; var st = ""; var stc = ""
    if (hasIn && hasOut) { msg = "✅ تم تسجيل حضورك وانصرافك اليوم"; cls = "success"; st = "انصرف"; stc = "gray" }
    else if (hasIn) {
        when {
            nm < T.mins(co.from) -> { msg = "✅ تم تسجيل حضورك — الانصراف يبدأ ${T.ar12(co.from)}"; cls = "success" }
            outOpen -> { msg = "🚪 وقت الانصراف مفتوح — سجّل انصرافك"; cls = "warning"; coE = true }
            else -> { msg = "🚪 انتهى وقت الانصراف"; cls = "error" }
        }
        st = "حاضر الآن"; stc = "green"
    } else {
        when {
            td.b("excuseCheckout") == true -> {
                when {
                    outOpen -> { msg = "✅ تم قبول عذرك — سجّل انصرافك"; cls = "success"; coE = true }
                    nm < T.mins(co.from) -> { msg = "✅ تم قبول عذرك — الانصراف يبدأ ${T.ar12(co.from)}"; cls = "success" }
                    else -> { msg = "🚪 تم قبول عذرك — انتهى وقت الانصراف"; cls = "error" }
                }
                st = "عذر مقبول"; stc = "blue"
            }
            td.b("excuseCheckout") == false -> { msg = "❌ تم رفض عذرك"; cls = "error"; st = "رُفض العذر"; stc = "red" }
            nm < T.mins(ci.from) -> { msg = "⏳ لم يبدأ وقت الحضور — يبدأ ${T.ar12(ci.from)}"; st = "لم يبدأ الدوام"; stc = "gray" }
            inOpen -> { msg = "✅ وقت الحضور مفتوح — سجّل حضورك الآن"; cls = "success"; ciE = true; st = "غائب"; stc = "red" }
            else -> { msg = "⛔ انتهى وقت الحضور — يمكنك تقديم عذر"; cls = "error"; st = "غائب"; stc = "red" }
        }
    }
    val pl = m.partialLeaveToday
    if (pl != null && pl.has("fromTime") && pl.has("toTime")) {
        val f = T.mins(pl.s("fromTime")); val t = T.mins(pl.s("toTime"))
        when {
            nm in f..t -> { ciE = false; coE = false; msg = "⏱ أنت في إجازة زمنية الآن (${pl.s("fromTime")} — ${pl.s("toTime")})"; cls = "warning"; st = "إجازة زمنية"; stc = "purple" }
            nm < f -> msg += " | إجازة زمنية: ${pl.s("fromTime")}–${pl.s("toTime")}"
            else -> msg += " | انتهت الإجازة الزمنية ${pl.s("toTime")}"
        }
    }
    if (m.geoEnforced && m.geoOk == false) { ciE = false; coE = false }
    return WinState(msg, cls, ciE, coE, st, stc)
}
