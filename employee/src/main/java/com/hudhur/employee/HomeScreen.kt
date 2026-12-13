package com.hudhur.employee

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import com.hudhur.core.data.Err
import com.hudhur.core.data.Repo
import com.hudhur.core.data.Reports
import com.hudhur.core.data.message
import com.hudhur.core.data.userMessage
import com.hudhur.core.model.Company
import com.hudhur.core.model.Member
import com.hudhur.core.model.PunchType
import com.hudhur.core.model.Shift
import com.hudhur.core.ui.L
import com.hudhur.core.ui.components.AppCard
import com.hudhur.core.ui.components.Pill
import com.hudhur.core.ui.components.StatCard
import com.hudhur.core.ui.components.StatRow
import com.hudhur.core.ui.theme.Brand
import com.hudhur.core.util.Biometric
import com.hudhur.core.util.Fix
import com.hudhur.core.util.Geo
import com.hudhur.core.util.LocationHelper
import com.hudhur.core.util.TimeUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    activity: FragmentActivity, vm: EmployeeViewModel, co: Company, m: Member,
    padding: PaddingValues, snackbar: SnackbarHostState,
) {
    val branch by vm.myBranch.collectAsState()
    val records by vm.monthRecords.collectAsState()
    val requests by vm.requests.collectAsState()
    val scope = rememberCoroutineScope()

    var now by remember { mutableStateOf(TimeUtils.localNow(co.tzOffsetMin)) }
    LaunchedEffect(co.tzOffsetMin) { while (true) { now = TimeUtils.localNow(co.tzOffsetMin); delay(1000) } }

    var fix by remember { mutableStateOf<Fix?>(null) }
    var locating by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var lastError by remember { mutableStateOf<String?>(null) }

    val refreshLocation: () -> Unit = {
        scope.launch {
            locating = true
            fix = LocationHelper.currentFix(activity)
            locating = false
        }
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.values.any { it }) refreshLocation() else lastError = message(Err.NO_LOCATION_PERMISSION)
    }
    LaunchedEffect(Unit) {
        if (LocationHelper.hasPermission(activity)) refreshLocation() else permLauncher.launch(LocationHelper.permissions)
    }

    val today = now.toLocalDate()
    val todayYmd = TimeUtils.ymd(today)
    val shift = branch?.shift ?: Shift()
    val todaySummary = Reports.summarize(records.filter { it.ymd == todayYmd }, { shift }, co.tzOffsetMin).firstOrNull()
    val checkedIn = todaySummary?.checkIn != null
    val checkedOut = todaySummary?.checkOut != null
    val nextType = if (!checkedIn) PunchType.IN else if (!checkedOut) PunchType.OUT else null

    val distance = branch?.let { b -> fix?.let { Geo.distanceM(it.lat, it.lng, b.lat, b.lng, b.cosLat) } }
    val inside = m.allowRemote || (distance != null && branch != null && distance <= branch!!.radiusM)

    val doPunch: () -> Unit = punch@{
        val type = nextType ?: return@punch
        scope.launch {
            busy = true; lastError = null
            try {
                if (!LocationHelper.hasPermission(activity)) { permLauncher.launch(LocationHelper.permissions); return@launch }
                val f = LocationHelper.currentFix(activity) ?: throw com.hudhur.core.data.HudhurException(Err.NO_LOCATION)
                fix = f
                if (Biometric.available(activity)) {
                    val err = Biometric.authenticate(
                        activity,
                        if (type == PunchType.IN) L.t("تسجيل الحضور", "Check in") else L.t("تسجيل الانصراف", "Check out"),
                        L.t("ضع بصمتك للتأكيد", "Confirm with your fingerprint"),
                    )
                    if (err != null) throw com.hudhur.core.data.HudhurException(Err.BIOMETRIC_FAILED)
                }
                val rec = Repo.punch(activity, type, f)
                val t = rec.at?.let { TimeUtils.fmtTs(it, co.tzOffsetMin) } ?: ""
                snackbar.showSnackbar(
                    if (type == PunchType.IN) L.t("✅ تم تسجيل حضورك الساعة $t", "✅ Checked in at $t")
                    else L.t("👋 تم تسجيل انصرافك الساعة $t", "👋 Checked out at $t"),
                )
            } catch (e: Exception) {
                lastError = e.userMessage()
            } finally { busy = false }
        }
    }

    Column(
        Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Clock
        Text(TimeUtils.fmtDate(today), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(TimeUtils.fmtTime(now), fontSize = 40.sp, fontWeight = FontWeight.Black)
        Text(
            "${branch?.name ?: "--"} • ${L.t("الدوام", "Shift")} ${shift.start} - ${shift.end}",
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp,
        )
        Spacer(Modifier.height(24.dp))

        PunchButton(nextType = nextType, busy = busy, enabled = !busy && nextType != null, onClick = doPunch)

        Spacer(Modifier.height(16.dp))
        // Location status
        Row(verticalAlignment = Alignment.CenterVertically) {
            when {
                m.allowRemote -> Pill(L.t("مسموح لك التسجيل من أي مكان", "Remote check-in allowed"), Brand.Sky)
                locating -> Pill(L.t("جاري تحديد موقعك…", "Locating…"), Brand.Amber)
                fix == null -> Pill(L.t("الموقع غير متاح", "Location unavailable"), Brand.Rose)
                fix!!.mock -> Pill(message(Err.MOCK_LOCATION), Brand.Rose)
                inside -> Pill(L.t("داخل نطاق الفرع • ${distance?.toInt()}م", "Inside zone • ${distance?.toInt()}m"), Brand.Emerald)
                else -> Pill(L.t("خارج النطاق • ${distance?.toInt()}م", "Outside zone • ${distance?.toInt()}m"), Brand.Rose)
            }
            TextButton(onClick = refreshLocation) {
                Icon(Icons.Filled.MyLocation, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(L.t("تحديث", "Refresh"))
            }
        }
        lastError?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
        }

        Spacer(Modifier.height(20.dp))
        StatRow {
            StatCard(L.t("الحضور", "Check-in"), todaySummary?.checkIn?.let { TimeUtils.fmtTime(it) } ?: "--", Brand.Emerald, Icons.Outlined.CheckCircle, Modifier.weight(1f))
            StatCard(L.t("الانصراف", "Check-out"), todaySummary?.checkOut?.let { TimeUtils.fmtTime(it) } ?: "--", Brand.Indigo, Icons.Outlined.Logout, Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))

        val allSummaries = Reports.summarize(records, { shift }, co.tzOffsetMin)
        val totals = Reports.monthTotals(m.uid, TimeUtils.ym(today), allSummaries, shift, requests, today)
        StatRow {
            StatCard(L.t("تأخير اليوم", "Late today"), "${todaySummary?.lateMin ?: 0} ${L.t("د", "m")}", Brand.Amber, Icons.Outlined.Timer, Modifier.weight(1f))
            StatCard(L.t("تأخير الشهر", "Late this month"), "${totals.lateMin} ${L.t("د", "m")}", Brand.Rose, Icons.Outlined.AccessTime, Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        AppCard {
            Text(L.t("ملخص الشهر", "This month"), fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                MiniStat(L.t("حضور", "Present"), totals.presentDays.toString(), Brand.Emerald)
                MiniStat(L.t("تأخير", "Late"), totals.lateDays.toString(), Brand.Amber)
                MiniStat(L.t("غياب", "Absent"), totals.absentDays.toString(), Brand.Rose)
                MiniStat(L.t("إجازة", "Leave"), totals.leaveDays.toString(), Brand.Sky)
                MiniStat(L.t("ساعات", "Hours"), TimeUtils.fmtDuration(totals.workedMin), MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

@Composable
private fun MiniStat(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = color, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PunchButton(nextType: String?, busy: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val color = when (nextType) {
        PunchType.IN -> Brand.Emerald
        PunchType.OUT -> Brand.Indigo
        else -> Color(0xFF5B6582)
    }
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        initialValue = 1f, targetValue = if (enabled) 1.06f else 1f,
        animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "scale",
    )
    Box(
        Modifier.size(210.dp).scale(pulse).clip(CircleShape)
            .background(Brush.radialGradient(listOf(color.copy(alpha = .35f), color.copy(alpha = .05f))))
            .border(2.dp, color.copy(alpha = .6f), CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (busy) CircularProgressIndicator(color = color)
            else Icon(Icons.Filled.Fingerprint, null, Modifier.size(84.dp), tint = color)
            Spacer(Modifier.height(8.dp))
            Text(
                when (nextType) {
                    PunchType.IN -> L.t("تسجيل الحضور", "Check in")
                    PunchType.OUT -> L.t("تسجيل الانصراف", "Check out")
                    else -> L.t("اكتمل يومك ✓", "Day complete ✓")
                },
                fontWeight = FontWeight.Bold, fontSize = 18.sp, color = color,
            )
        }
    }
}
