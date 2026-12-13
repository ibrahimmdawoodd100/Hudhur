package com.hudhur.employee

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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.ValueEventListener
import com.hudhur.core.data.Node
import com.hudhur.core.data.asNode
import com.hudhur.core.data.b
import com.hudhur.core.data.children
import com.hudhur.core.data.has
import com.hudhur.core.data.l
import com.hudhur.core.data.list
import com.hudhur.core.data.node
import com.hudhur.core.data.s
import com.hudhur.core.data.userMessage
import com.hudhur.core.logic.EXCUSE_TYPES
import com.hudhur.core.logic.LEAVE_SHORT
import com.hudhur.core.logic.LEAVE_TYPES
import com.hudhur.core.logic.T
import com.hudhur.core.logic.forToday
import com.hudhur.core.ui.BCard
import com.hudhur.core.ui.Badge
import com.hudhur.core.ui.Btn
import com.hudhur.core.ui.C
import com.hudhur.core.ui.DateField
import com.hudhur.core.ui.Empty
import com.hudhur.core.ui.Field
import com.hudhur.core.ui.Hint
import com.hudhur.core.ui.IconTxt
import com.hudhur.core.ui.InfoRow
import com.hudhur.core.ui.Page
import com.hudhur.core.ui.Row2
import com.hudhur.core.ui.SectionTitle
import com.hudhur.core.ui.Select
import com.hudhur.core.ui.Spinner
import com.hudhur.core.ui.Stat
import com.hudhur.core.ui.TimeField
import com.hudhur.core.ui.TopBar
import com.hudhur.core.ui.Ui
import com.hudhur.core.ui.rememberScope
import com.hudhur.core.ui.task
import com.hudhur.core.util.BioError
import kotlinx.coroutines.delay

/** A live value of a database path (the old .on('value') listeners). */
@Composable
fun live(m: EmpModel, path: String, query: ((com.google.firebase.database.DatabaseReference) -> com.google.firebase.database.Query)? = null): Any? {
    var v by remember(path) { mutableStateOf<Any?>(null) }
    DisposableEffect(path) {
        val r = m.ref(path); val q = query?.invoke(r) ?: r
        val l = object : ValueEventListener {
            override fun onDataChange(s: DataSnapshot) { v = s.value ?: emptyMap<String, Any?>() }
            override fun onCancelled(e: DatabaseError) {}
        }
        q.addValueEventListener(l)
        onDispose { q.removeEventListener(l) }
    }
    return v
}

@Composable
fun FpButton(icon: String, scanning: Boolean, size: Int = 120, enabled: Boolean = true, ring: Color = C.Gold, onClick: () -> Unit) {
    val tr = rememberInfiniteTransition(label = "fp")
    val pulse by tr.animateFloat(1f, 1.08f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "p")
    Box(
        Modifier.size(size.dp).scale(if (scanning) pulse else 1f).clip(CircleShape).background(C.Surface)
            .border(3.dp, if (scanning) C.Gold else ring.copy(alpha = if (enabled) 1f else .3f), CircleShape)
            .alpha(if (enabled) 1f else .4f).clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center,
    ) { Text(icon, fontSize = (size * .45).sp) }
}

@Composable
fun MainScreen(act: MainActivity, m: EmpModel, onLogout: () -> Unit, onReplaced: () -> Unit) {
    var tab by remember { mutableStateOf("home") }
    val notifs = live(m, "notifications/${m.eid}")
    val unread = EmpModel.unreadOf(notifs)
    // refresh when today/{eid} changes (todayChangeListener)
    val todayLive = live(m, "today/${m.eid}")
    val scope = rememberScope()
    LaunchedEffect(todayLive) { runCatching { m.refresh(); m.checkGeo() } }
    LaunchedEffect(Unit) {
        m.keepSynced(); m.syncOffset()
        act.onPerms = { scope.task { m.locate() } }
        act.requestPerms()
    }
    fun handleBio(e: Throwable) {
        if (e is BioError) when (e.kind) {
            "DeviceReplaced" -> { Ui.err("تم استبدال جهازك — يُعاد تحميل التطبيق"); onReplaced() }
            "CredMismatch" -> { Ui.err("معرف البصمة مختلف - اضغط إعادة تسجيل البصمة"); m.reBio = true }
            "Abort" -> Ui.toast("تم إلغاء الطلب - حاول مجددا")
            "AlreadyPending" -> Ui.toast(e.message ?: "")
            "NotSupported" -> Ui.err(e.message ?: "")
            else -> { Ui.err(e.message ?: "لم يتم التعرف على البصمة"); m.reBio = true }
        } else Ui.err(e.userMessage())
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(m.info.s("nameAr").ifBlank { m.info.s("name") }.ifBlank { "الشركة" }, m.warehouseName,
            start = { Text(m.info.s("logo").ifBlank { "🏭" }, fontSize = 28.sp) }) {
            IconTxt("🔔", unread) { tab = "notifs" }
            IconTxt("🚪") { onLogout() }
        }
        Box(Modifier.weight(1f)) {
            when (tab) {
                "home" -> HomeTab(act, m, ::handleBio)
                "hist" -> HistoryTab(m)
                "excuse" -> ExcuseTab(m)
                "leave" -> LeaveTab(act, m, ::handleBio)
                "notifs" -> NotifsTab(m, notifs)
            }
        }
        Row(Modifier.fillMaxWidth().background(C.Surface).navigationBarsPadding().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceAround) {
            listOf("home" to ("🏠" to "الرئيسية"), "hist" to ("📋" to "سجلاتي"), "excuse" to ("📝" to "عذر"), "leave" to ("🌴" to "إجازة"), "notifs" to ("🔔" to "الإشعارات")).forEach { (k, v) ->
                Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable { tab = k }.padding(horizontal = 10.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box { Text(v.first, fontSize = 22.sp); if (k == "notifs" && unread > 0) Text("$unread", Modifier.align(Alignment.TopEnd).clip(CircleShape).background(C.Red).padding(horizontal = 4.dp), color = Color.White, fontSize = 9.sp) }
                    Text(v.second, fontSize = 11.sp, color = if (tab == k) C.Gold else C.Text2, fontWeight = if (tab == k) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
    }
}


@Composable
fun HomeTab(act: MainActivity, m: EmpModel, onBioErr: (Throwable) -> Unit) {
    val scope = rememberScope()
    var now by remember { mutableStateOf(T.now()) }
    LaunchedEffect(Unit) { while (true) { now = T.now(); delay(1000) } }
    var minute by remember { mutableIntStateOf(0) }
    LaunchedEffect(now.minute) { minute = now.minute }
    var scanning by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf("اضغط أحد الزرين أدناه للتسجيل") }
    var fpIcon by remember { mutableStateOf("🫆") }
    val w = remember(m.today, m.settings, m.emp, m.onLeave, m.partialLeaveToday, m.geoOk, m.whSchedule, minute) { winState(m) }

    fun rec(type: String) {
        if (scanning) { Ui.toast("يوجد طلب بصمة قيد التنفيذ - انتظر..."); return }
        scanning = true; hint = "جاري طلب بصمة الجهاز..."
        scope.task(onError = { e -> scanning = false; fpIcon = "🫆"; hint = "فشل: " + (e.message ?: ""); if (e is BioError) onBioErr(e) else Ui.err(e.userMessage()) }) {
            val msg = m.recBio(act, type)
            scanning = false; fpIcon = "✅"; hint = "✅ تم التحقق"
            Ui.ok(msg)
            delay(2000); fpIcon = "🫆"; hint = "اضغط أحد الزرين أدناه للتسجيل"
        }
    }

    Page {
        // clock
        BCard {
            Text(T.clock(now), fontSize = 40.sp, fontWeight = FontWeight.Black, color = C.Gold, modifier = Modifier.align(Alignment.CenterHorizontally))
            Text(T.longDate(now), color = C.Text2, modifier = Modifier.align(Alignment.CenterHorizontally))
        }
        // profile
        BCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(52.dp).clip(CircleShape).background(C.Gold.copy(.2f)), contentAlignment = Alignment.Center) {
                    Text(m.name.take(1).ifBlank { "?" }, fontSize = 24.sp, fontWeight = FontWeight.Black, color = C.Gold)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(m.name, fontWeight = FontWeight.Black, fontSize = 17.sp)
                    Hint("الرقم الوظيفي: " + m.emp.s("empId"))
                    Hint(m.emp.s("role") + (if (m.warehouseName.isNotBlank()) " · " + m.warehouseName else ""), C.Gold)
                }
                if (w.status.isNotBlank()) Badge(w.status, C.named(w.statusColor))
            }
        }
        // GPS
        BCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(when (m.gpsState) { "ok" -> C.Green; "err" -> C.Red; else -> C.Gold }))
                Spacer(Modifier.width(8.dp))
                Text(m.gpsText, Modifier.weight(1f), fontSize = 13.sp, maxLines = 2)
                IconTxt("↻") { scope.task { m.locate() } }
            }
        }
        if (m.geoEnforced && m.geoOk == false && m.geoMsg != null) Alert("📍", m.geoMsg!!, C.Red)
        if (m.reBio) BCard(border = C.Gold) {
            Text("⚠️ مشكلة في البصمة — أعد تسجيل بصمتك على هذا الجهاز", color = C.Gold, fontWeight = FontWeight.Bold)
            Btn("🫆 إعادة تسجيل البصمة") { scope.task(onError = { Ui.err("فشل إعادة التسجيل") }) { m.reRegisterBio(act); Ui.ok("تم إعادة تسجيل البصمة بنجاح") } }
        }
        m.activeMission?.let { (_, am) ->
            BCard(border = C.Purple) {
                SectionTitle("📋 لديك زمنية اليوم", C.Purple)
                Text(am.s("name").ifBlank { am.s("description") }.ifBlank { "مهمة" }, fontWeight = FontWeight.Bold)
                if (am.has("location")) Hint("📍 " + am.s("location"), size = 13)
                Hint("⏰ " + missionTime(am), size = 13)
                Hint("الحالة: " + if (am.s("status") == "started") "🟢 جارية" else "⏳ بانتظار البدء", size = 13)
            }
        }
        if (w.leave) Banner("🌴", "أنت في إجازة اليوم", C.Purple)
        else if (w.holiday != null) Banner("🎉", "${w.holiday} — لا يوجد دوام", C.Text2)
        else {
            // time windows
            val sc = m.schedule(); val nm = T.nowMins(now)
            BCard {
                SectionTitle("⏰ أوقات الدوام")
                WinRow("🟢 الحضور", "${T.ar12(sc.checkIn.from)} — ${T.ar12(sc.checkIn.to)}", com.hudhur.core.logic.Sched.open(sc.checkIn, nm))
                WinRow("🔴 الانصراف", "${T.ar12(sc.checkOut.from)} — ${T.ar12(sc.checkOut.to)}", com.hudhur.core.logic.Sched.open(sc.checkOut, nm))
            }
            // fingerprint
            BCard {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { FpButton(fpIcon, scanning, enabled = true) {} }
                Text(hint, color = C.Text2, fontSize = 13.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
                if (w.msg.isNotBlank()) {
                    val c = when (w.cls) { "success" -> C.Green; "warning" -> C.Gold; "error" -> C.Red; else -> C.Text2 }
                    Text(w.msg, Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(c.copy(.12f)).padding(10.dp), color = c, textAlign = TextAlign.Center, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                Row2 {
                    Btn("✅ تسجيل حضور", Modifier.weight(1f), C.Green, enabled = w.ciEnabled && !scanning) { rec("in") }
                    Btn("🚪 تسجيل انصراف", Modifier.weight(1f), C.Red, enabled = w.coEnabled && !scanning) { rec("out") }
                }
            }
        }
        // today's delay (loadMonthlyDelay)
        val td = m.today
        val dm = td.l("delayMins")
        if (td.has("checkIn") && dm > 0) Alert("⚠️", "تأخير اليوم: $dm دقيقة" + (if (dm >= 60) " (${dm / 60} ساعة و${dm % 60} دقيقة)" else ""), C.Orange)
        // today stats
        BCard {
            SectionTitle("📊 إحصائيات اليوم")
            Row2 {
                Stat(T.f12(td.s("checkIn")), "الحضور", C.Green, Modifier.weight(1f))
                Stat(T.f12(td.s("checkOut")), "الانصراف", C.Red, Modifier.weight(1f))
            }
            val hrs = if (td.has("checkIn") && td.has("checkOut")) {
                val a = T.parseIso(td.s("checkIn")); val b = T.parseIso(td.s("checkOut"))
                if (a != null && b != null) "%.1f ساعة".format((b.toInstant().toEpochMilli() - a.toInstant().toEpochMilli()) / 3600000.0) else "--"
            } else "--"
            InfoRow("ساعات العمل", hrs)
            InfoRow("الموقع", td.s("locationName").ifBlank { m.placeName ?: "--" })
            val delayTxt = if (td.has("checkIn")) {
                val t = T.parseIso(td.s("checkIn"))
                val d = if (t != null) maxOf(0, t.hour * 60 + t.minute - T.mins(m.schedule().checkIn.from)) else 0
                if (d > 0) "$d دقيقة" else "✅ لا يوجد تأخير"
            } else "--"
            InfoRow("التأخير", delayTxt)
        }
    }
}

fun missionTime(m: Node): String = when {
    m.has("startTime") -> "${T.ar12(m.s("startTime"))} — ${T.ar12(m.s("endTime"))}"
    m.has("expectedTime") -> T.ar12(m.s("expectedTime"))
    else -> "--"
}

@Composable
fun WinRow(label: String, range: String, open: Boolean) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(90.dp), fontWeight = FontWeight.Bold)
        Text(range, Modifier.weight(1f), color = C.Text2)
        Badge(if (open) "مفتوح" else "مغلق", if (open) C.Green else C.Red)
    }
}

@Composable
fun Alert(icon: String, text: String, color: Color) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(color.copy(.12f)).border(1.dp, color.copy(.4f), RoundedCornerShape(12.dp)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(icon, fontSize = 20.sp); Spacer(Modifier.width(8.dp)); Text(text, color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun Banner(icon: String, text: String, color: Color) {
    BCard(border = color) {
        Text(icon, fontSize = 48.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
        Text(text, color = color, fontSize = 18.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }
}

// ── history ─────────────────────────────────────────────────────────────
@Composable
fun HistoryTab(m: EmpModel) {
    var recs by remember { mutableStateOf<List<Node>?>(null) }
    LaunchedEffect(Unit) {
        recs = runCatching { m.ref("records").orderByChild("empId").equalTo(m.eid).list().map { it.second }.sortedByDescending { it.s("timestamp") } }.getOrElse { Ui.err("خطأ في التحميل"); emptyList() }
    }
    Page {
        Text("📋 سجلاتي", fontSize = 20.sp, fontWeight = FontWeight.Black)
        val r = recs
        when {
            r == null -> Spinner()
            r.isEmpty() -> Empty("📭", "لا توجد سجلات بعد")
            else -> {
                val typeLabel = mapOf("in" to "حضور", "out" to "انصراف", "mission_start" to "بدء زمنية", "mission_end" to "إنهاء زمنية")
                val typeColor = mapOf("in" to C.Green, "out" to C.Red, "mission_start" to C.Purple, "mission_end" to C.Purple)
                r.groupBy { T.parseIso(it.s("timestamp"))?.toLocalDate() }.forEach { (d, list) ->
                    Text(d?.let { T.shortDay(it) } ?: "--", color = C.Gold, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                    list.forEach { rec ->
                        BCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Badge(typeLabel[rec.s("type")] ?: rec.s("type"), typeColor[rec.s("type")] ?: C.Green)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(T.f12(rec.s("timestamp")), fontWeight = FontWeight.Bold)
                                    Hint(rec.s("locationName").ifBlank { "موقع غير محدد" })
                                    if (rec.s("type") == "in" && rec.l("delayMins") > 0) Hint("⚠️ تأخير ${rec.l("delayMins")} دقيقة", C.Orange)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ── excuse ──────────────────────────────────────────────────────────────
@Composable
fun ExcuseTab(m: EmpModel) {
    val scope = rememberScope()
    var type by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }
    var list by remember { mutableStateOf<List<Node>?>(null) }
    var td by remember { mutableStateOf<Node?>(null) }
    LaunchedEffect(reload) {
        runCatching {
            td = m.ref("today/${m.eid}").node()
            list = m.ref("excuses").orderByChild("empId").equalTo(m.eid).list().map { it.second }.sortedByDescending { it.l("createdAt") }
        }.onFailure { list = emptyList() }
    }
    Page {
        Text("📝", fontSize = 40.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
        Text("تسجيل عذر", fontSize = 20.sp, fontWeight = FontWeight.Black, color = C.Gold, modifier = Modifier.align(Alignment.CenterHorizontally))
        BCard {
            Hint("حالة اليوم")
            val t = td
            val (txt, col) = when {
                t == null -> "جاري التحميل..." to C.Text2
                t.has("checkIn") && t.has("checkOut") -> "حاضر — سجّل حضوراً وانصرافاً" to C.Green
                t.has("checkIn") -> "حضر بدون تسجيل انصراف" to C.Gold
                else -> "غائب" to C.Red
            }
            Text(txt, color = col, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
        BCard {
            SectionTitle("إرسال عذر جديد")
            Hint("نوع العذر")
            EXCUSE_TYPES.forEach { (k, v) ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { type = k }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(type == k, { type = k }); Text(v)
                }
            }
            Field(reason, { reason = it }, "سبب العذر", lines = 3, placeholder = "اكتب سبب عذرك هنا...")
            Btn("📤 إرسال العذر للمدير") {
                if (type.isBlank()) { Ui.err("اختر نوع العذر"); return@Btn }
                if (reason.isBlank()) { Ui.err("اكتب سبب العذر"); return@Btn }
                scope.task("جاري إرسال العذر...") { m.submitExcuse(type, reason.trim()); Ui.ok("تم إرسال العذر بنجاح"); type = ""; reason = ""; reload++ }
            }
        }
        Text("الأعذار السابقة", fontWeight = FontWeight.Bold)
        val l = list
        when {
            l == null -> Spinner()
            l.isEmpty() -> Empty("📝", "لا توجد أعذار سابقة")
            else -> l.forEach { ex ->
                BCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(EXCUSE_TYPES_EMP[ex.s("type")] ?: ex.s("type"), Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        StatusBadge(ex.s("status"), mapOf("pending" to "⏳ بانتظار المراجعة", "approved" to "✅ مقبول", "rejected" to "❌ مرفوض"))
                    }
                    if (ex.has("date")) Hint(ex.s("date"))
                    Text(ex.s("reason"), color = C.Text2, fontSize = 13.sp)
                }
            }
        }
    }
}

val EXCUSE_TYPES_EMP = mapOf("no_checkin" to "❌ لم أسجل حضوراً", "no_checkout" to "🚪 لم أسجل انصرافاً", "no_both" to "⚠️ لم أسجل الحضور ولا الانصراف")

@Composable
fun StatusBadge(st: String, labels: Map<String, String>) {
    Badge(labels[st] ?: st, when (st) { "approved" -> C.Green; "rejected" -> C.Red; else -> C.Gold })
}

// ── leave + missions + partial leave ────────────────────────────────────
@Composable
fun LeaveTab(act: MainActivity, m: EmpModel, onBioErr: (Throwable) -> Unit) {
    val scope = rememberScope()
    var reload by remember { mutableIntStateOf(0) }
    var missions by remember { mutableStateOf<List<Pair<String, Node>>?>(null) }
    var leaves by remember { mutableStateOf<List<Node>?>(null) }
    LaunchedEffect(reload) {
        missions = runCatching { m.ref("missions").orderByChild("empId").equalTo(m.eid).list().sortedByDescending { it.second.s("assignedAt").ifBlank { it.second.l("createdAt").toString() } } }.getOrElse { emptyList() }
        leaves = runCatching { m.ref("leaves").orderByChild("empId").equalTo(m.eid).list().map { it.second }.sortedByDescending { it.l("createdAt") }.take(8) }.getOrElse { emptyList() }
    }
    val todayStr = T.dateStr()
    val approval = live(m, "todayPartialLeave/${m.eid}").asNode().ifEmpty { null }
    val plRec = live(m, "partialLeaveRecords/${m.eid}/$todayStr").asNode()
    val tdLive = live(m, "today/${m.eid}").asNode().forToday(todayStr)
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); tick++ } }
    val card = remember(approval, plRec, tdLive, m.geoOk, tick) { partialCard(approval, plRec, tdLive.has("checkIn"), m.geoEnforced, m.geoOk) }

    var date by remember { mutableStateOf("") }
    var ltype by remember { mutableStateOf("paid") }
    var from by remember { mutableStateOf("") }
    var to by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("") }

    Page {
        SectionTitle("📋 المهام المُسندة إليك")
        val ms = missions
        when {
            ms == null -> Spinner()
            ms.isEmpty() -> Empty("📋", "لا توجد زمنيات مسندة إليك")
            else -> ms.forEach { (key, mi) ->
                val st = mi.s("status")
                val active = (st == "assigned" || st == "started") && mi.s("date") == todayStr
                BCard(border = if (active) C.Purple else C.Border) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("📋 " + mi.s("name").ifBlank { mi.s("description") }.ifBlank { "مهمة" }, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                        Badge(mapOf("assigned" to "⏳ بانتظار البدء", "started" to "🟢 جارية الآن", "completed" to "✅ مكتملة", "cancelled" to "❌ ملغاة")[st] ?: st,
                            when (st) { "started" -> C.Green; "completed", "cancelled" -> C.Text2; else -> C.Gold })
                    }
                    if (mi.has("location")) Hint("📍 " + mi.s("location"), size = 13)
                    Hint("📅 التاريخ: " + mi.s("date").ifBlank { "--" }, size = 13)
                    Hint("⏰ الوقت: " + missionTime(mi), size = 13)
                    if (mi.has("description") && mi.has("name")) Hint("📝 " + mi.s("description"), size = 13)
                    if (mi.has("startedAt")) Hint("▶️ بدأت: " + T.f12(mi.s("startedAt")), C.Green)
                    if (mi.has("completedAt")) Hint("⏹ انتهت: " + T.f12(mi.s("completedAt")))
                    if (st == "assigned" && mi.s("date") == todayStr) Btn("▶️ بدء الزمنية — تسجيل بالبصمة") {
                        scope.task("جاري التحقق من البصمة...", onError = onBioErr) { Ui.ok(m.mission(act, key, true)); reload++ }
                    }
                    if (st == "started" && mi.s("date") == todayStr) Btn("⏹ إنهاء الزمنية — تسجيل بالبصمة", color = C.Purple) {
                        scope.task("جاري التحقق من البصمة...", onError = onBioErr) { Ui.ok(m.mission(act, key, false)); reload++ }
                    }
                }
            }
        }

        if (card.show) {
            if (card.needCheckIn) BCard(border = C.Red) {
                Text("⏱ إجازة زمنية مُعتمدة اليوم", color = C.Red, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterHorizontally))
                Hint("🔒 سجّل حضورك اليوم أولاً حتى تقدر تستخدم بصمتي المغادرة والعودة", size = 13)
            } else BCard(border = C.Blue) {
                Text(card.title, color = C.Blue, fontWeight = FontWeight.Bold)
                val c = if (card.warn) C.Gold else C.Green
                Text(card.msg, Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(c.copy(.12f)).padding(10.dp), color = c, fontSize = 13.sp, textAlign = TextAlign.Center)
                card.geoMsg?.let { Text(it, Modifier.fillMaxWidth(), color = if (it.startsWith("📍")) C.Red else C.Gold, textAlign = TextAlign.Center, fontSize = 13.sp) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally)) {
                    listOf(Triple("departure", card.depActive, card.depDone), Triple("return", card.retActive, card.retDone)).forEach { (t, activeB, done) ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            FpButton(if (done) "✅" else "🫆", false, 72, enabled = activeB || done, ring = if (done) C.Green else if (t == "departure") C.Green else C.Red) {
                                if (activeB) scope.task("جاري تسجيل البصمة...", onError = onBioErr) { Ui.ok(m.recPartial(act, t)) }
                            }
                            Text(if (t == "departure") (if (done) "✅ تم المغادرة" else "🚶 المغادرة") else (if (done) "✅ تم العودة" else "🔄 العودة"),
                                fontSize = 12.sp, color = if (done) C.Green else C.Text2)
                        }
                    }
                }
                Hint("💡 بصمة المغادرة قبل الإجازة وبصمة العودة بعدها ضرورية لاعتبار الإجازة مقبولة")
            }
        }

        Text("🌴", fontSize = 48.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
        Text("طلب إجازة", fontSize = 20.sp, fontWeight = FontWeight.Black, color = C.Purple, modifier = Modifier.align(Alignment.CenterHorizontally))
        Text("الإجازات المقدّمة", fontWeight = FontWeight.Bold)
        val ls = leaves
        when {
            ls == null -> Spinner()
            ls.isEmpty() -> Empty("🌴", "لا توجد إجازات مقدّمة")
            else -> ls.forEach { l ->
                BCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(l.s("date").ifBlank { "--" }, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                        StatusBadge(l.s("status"), mapOf("pending" to "⏳ بانتظار", "approved" to "✅ مقبولة", "rejected" to "❌ مرفوضة"))
                    }
                    val lt = l.s("leaveType").ifBlank { "paid" }
                    Badge(LEAVE_SHORT[lt] ?: lt, when (lt) { "unpaid" -> C.Red; "sick" -> C.Blue; "emergency" -> C.Orange; "partial" -> C.Blue; else -> C.Green })
                    if (lt == "partial" && l.has("fromTime")) Hint("⏰ من ${l.s("fromTime")} إلى ${l.s("toTime")}", C.Blue)
                    Text(l.s("reason"), color = C.Text2, fontSize = 13.sp)
                }
            }
        }
        BCard {
            SectionTitle("تقديم طلب إجازة")
            val tomorrow = T.dateStr(T.now().plusDays(1))
            Select("نوع الإجازة", LEAVE_TYPES.toList(), ltype, { ltype = it; if (it != "partial" && date.isNotBlank() && date < tomorrow) date = "" })
            DateField("تاريخ الإجازة", date, { date = it }, min = if (ltype == "partial") todayStr else tomorrow)
            if (ltype == "partial") Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, C.Blue, RoundedCornerShape(12.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("⏱ تفاصيل الإجازة الزمنية", color = C.Blue, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Row2 { TimeField("من الساعة", from, { from = it }, Modifier.weight(1f)); TimeField("إلى الساعة", to, { to = it }, Modifier.weight(1f)) }
                Hint("💡 بصمك قبل وبعد الإجازة يُسجَّل بشكل طبيعي")
            }
            Field(reason, { reason = it }, "سبب الإجازة", lines = 3, placeholder = "اكتب سبب الإجازة...")
            Btn("📤 تقديم طلب الإجازة") {
                scope.task("جاري إرسال الطلب...") {
                    m.submitLeave(date, reason.trim(), ltype, from, to)
                    Ui.ok("تم تقديم طلب الإجازة"); date = ""; reason = ""; from = ""; to = ""; reload++
                }
            }
        }
    }
}

// ── notifications ───────────────────────────────────────────────────────
@Composable
fun NotifsTab(m: EmpModel, raw: Any?) {
    val list = raw.asNode().children().sortedByDescending { it.second.s("timestamp") }
    LaunchedEffect(raw) { m.markRead(list) }
    val icons = mapOf("approved" to "✅", "rejected" to "❌", "excuse_res" to "📝", "leave_res" to "🌴", "private_msg" to "💬", "broadcast" to "🔔",
        "loc_rejected" to "📍", "checkin" to "⏰", "checkout" to "🚪", "mission_assigned" to "📋", "mission" to "📋")
    Page {
        Text("🔔 الإشعارات", fontSize = 20.sp, fontWeight = FontWeight.Black)
        when {
            raw == null -> Spinner()
            list.isEmpty() -> Empty("🔕", "لا توجد إشعارات")
            else -> list.forEach { (_, n) ->
                val private = n.s("type") == "private_msg"
                BCard(border = if (private) C.Purple else if (n.b("read") != true) C.Gold else C.Border) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(icons[n.s("type")] ?: "🔔", fontSize = 18.sp)
                        if (private) Text(" رسالة خاصة من المدير", color = C.Purple, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        Hint(T.dateTime(n.s("timestamp")))
                    }
                    Text(n.s("message"), fontSize = 14.sp)
                }
            }
        }
    }
}
