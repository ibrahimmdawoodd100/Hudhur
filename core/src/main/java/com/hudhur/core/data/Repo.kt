package com.hudhur.core.data

import android.content.Context
import com.google.firebase.Timestamp
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.hudhur.core.model.Announcement
import com.hudhur.core.model.Attendance
import com.hudhur.core.model.Branch
import com.hudhur.core.model.Company
import com.hudhur.core.model.CompanyStatus
import com.hudhur.core.model.EmployeeRequest
import com.hudhur.core.model.Member
import com.hudhur.core.model.Payment
import com.hudhur.core.model.Plans
import com.hudhur.core.model.PunchType
import com.hudhur.core.model.RequestStatus
import com.hudhur.core.model.RequestType
import com.hudhur.core.model.Role
import com.hudhur.core.util.Device
import com.hudhur.core.util.Fix
import com.hudhur.core.util.Geo
import com.hudhur.core.util.TimeUtils
import java.util.Calendar
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

/** Firestore paths – mirrored 1:1 in firestore.rules. */
private object P {
    const val USERS = "users"
    const val COMPANIES = "companies"
    const val PLATFORM_ADMINS = "platformAdmins"
    const val PAYMENTS = "payments"
    const val BRANCHES = "branches"
    const val ATTENDANCE = "attendance"
    const val REQUESTS = "requests"
    const val ANNOUNCEMENTS = "announcements"
}

/** Single entry point for every read/write the three apps make. */
object Repo {
    private val db get() = HudhurFirebase.db
    private val auth get() = HudhurFirebase.auth
    private const val NET_TIMEOUT = 20_000L

    val uid: String? get() = auth.currentUser?.uid

    private fun company(cid: String) = db.collection(P.COMPANIES).document(cid)
    private fun user(uid: String) = db.collection(P.USERS).document(uid)

    // ───────────────────────────── generic listeners ─────────────────────────────

    private inline fun <reified T : Any> Query.flow(): Flow<List<T>> = callbackFlow {
        val reg = addSnapshotListener { snap, err ->
            if (err != null) { close(err); return@addSnapshotListener }
            trySend(snap?.toObjects(T::class.java).orEmpty())
        }
        awaitClose { reg.remove() }
    }

    private inline fun <reified T : Any> DocumentReference.flow(): Flow<T?> = callbackFlow {
        val reg = addSnapshotListener { snap, err ->
            if (err != null) { close(err); return@addSnapshotListener }
            trySend(snap?.toObject(T::class.java))
        }
        awaitClose { reg.remove() }
    }

    private suspend fun <T> net(block: suspend () -> T): T = withTimeout(NET_TIMEOUT) { block() }

    // ───────────────────────────── auth & session ─────────────────────────────

    data class Session(val member: Member, val company: Company)

    /** Sign in and verify the account belongs in [requiredRole]'s app. */
    suspend fun signIn(usernameOrEmail: String, password: String, requiredRole: String): Session = net {
        auth.signInWithEmailAndPassword(HudhurFirebase.loginEmail(usernameOrEmail), password).await()
        try { loadSession(requiredRole) } catch (e: Exception) { auth.signOut(); throw e }
    }

    suspend fun loadSession(requiredRole: String): Session = net {
        val id = uid ?: throw HudhurException(Err.BAD_LOGIN)
        val member = user(id).get(Source.SERVER).await().toObject(Member::class.java)
            ?: throw HudhurException(Err.NOT_MEMBER)
        if (member.role != requiredRole) throw HudhurException(Err.WRONG_APP)
        if (!member.active) throw HudhurException(Err.ACCOUNT_DISABLED)
        val company = company(member.companyId).get(Source.SERVER).await().toObject(Company::class.java)
            ?: throw HudhurException(Err.NOT_MEMBER)
        Session(member, company)
    }

    suspend fun signInPlatform(email: String, password: String) = net {
        auth.signInWithEmailAndPassword(HudhurFirebase.loginEmail(email), password).await()
        if (!isPlatformAdmin()) { auth.signOut(); throw HudhurException(Err.WRONG_APP) }
    }

    suspend fun isPlatformAdmin(): Boolean = net {
        val id = uid ?: return@net false
        db.collection(P.PLATFORM_ADMINS).document(id).get(Source.SERVER).await().exists()
    }

    fun signOut() = auth.signOut()

    suspend fun changePassword(current: String, new: String) = net {
        val u = auth.currentUser ?: throw HudhurException(Err.BAD_LOGIN)
        u.reauthenticate(EmailAuthProvider.getCredential(u.email!!, current)).await()
        u.updatePassword(new).await()
    }

    suspend fun sendPasswordReset(email: String) = net {
        auth.sendPasswordResetEmail(email.trim()).await()
    }

    /** Creates a Firebase Auth account without touching the current session. */
    private suspend fun createAccount(username: String, password: String): String {
        val creator = HudhurFirebase.creatorAuth
        val res = creator.createUserWithEmailAndPassword(HudhurFirebase.loginEmail(username), password).await()
        val newUid = res.user!!.uid
        creator.signOut()
        return newUid
    }

    // ───────────────────────────── shared reads ─────────────────────────────

    fun memberFlow(uid: String) = user(uid).flow<Member>()
    fun companyFlow(cid: String) = company(cid).flow<Company>()
    fun branchesFlow(cid: String) = company(cid).collection(P.BRANCHES).flow<Branch>()
    fun membersFlow(cid: String) = db.collection(P.USERS).whereEqualTo("companyId", cid).flow<Member>()
    fun announcementsFlow(cid: String) = company(cid).collection(P.ANNOUNCEMENTS)
        .orderBy("createdAt", Query.Direction.DESCENDING).limit(50).flow<Announcement>()

    // Only single-field / equality-only queries are used, so no composite indexes are needed.
    fun myAttendanceFlow(cid: String, uid: String, ym: Long) = company(cid).collection(P.ATTENDANCE)
        .whereEqualTo("uid", uid).whereEqualTo("ym", ym).flow<Attendance>()

    fun dayAttendanceFlow(cid: String, ymd: Long) = company(cid).collection(P.ATTENDANCE)
        .whereEqualTo("ymd", ymd).flow<Attendance>()

    fun monthAttendanceFlow(cid: String, ym: Long) = company(cid).collection(P.ATTENDANCE)
        .whereEqualTo("ym", ym).flow<Attendance>()

    fun myRequestsFlow(cid: String, uid: String) = company(cid).collection(P.REQUESTS)
        .whereEqualTo("uid", uid).flow<EmployeeRequest>()

    fun companyRequestsFlow(cid: String) = company(cid).collection(P.REQUESTS)
        .orderBy("createdAt", Query.Direction.DESCENDING).limit(150).flow<EmployeeRequest>()

    // ───────────────────────────── employee actions ─────────────────────────────

    /**
     * Records a check-in/out. Client checks give friendly messages; the same checks
     * (server time, one punch per day, device, geofence, subscription) are enforced by
     * firestore.rules so a modified app cannot bypass them.
     */
    suspend fun punch(context: Context, type: String, fix: Fix): Attendance = net {
        val me = uid ?: throw HudhurException(Err.BAD_LOGIN)
        // Source.SERVER fails fast when offline, so punches are never queued and replayed later.
        val member = user(me).get(Source.SERVER).await().toObject(Member::class.java)
            ?: throw HudhurException(Err.NOT_MEMBER)
        if (!member.active) throw HudhurException(Err.ACCOUNT_DISABLED)
        val co = company(member.companyId).get(Source.SERVER).await().toObject(Company::class.java)
            ?: throw HudhurException(Err.NOT_MEMBER)
        if (co.status != CompanyStatus.ACTIVE) throw HudhurException(Err.COMPANY_SUSPENDED)
        if (co.isExpired) throw HudhurException(Err.COMPANY_EXPIRED)
        if (member.branchId.isBlank()) throw HudhurException(Err.NO_BRANCH)
        val branch = company(co.id).collection(P.BRANCHES).document(member.branchId)
            .get(Source.SERVER).await().toObject(Branch::class.java) ?: throw HudhurException(Err.NO_BRANCH)
        if (fix.mock) throw HudhurException(Err.MOCK_LOCATION)

        val deviceId = Device.id(context)
        if (member.deviceId != null && member.deviceId != deviceId) throw HudhurException(Err.OTHER_DEVICE)

        if (!member.allowRemote) {
            val d = Geo.distanceM(fix.lat, fix.lng, branch.lat, branch.lng, branch.cosLat)
            if (d > branch.radiusM) throw HudhurException(Err.OUTSIDE_ZONE, "${d.toInt()}m / ${branch.radiusM.toInt()}m")
        }

        val today = TimeUtils.localNow(co.tzOffsetMin).toLocalDate()
        val ymd = TimeUtils.ymd(today)
        val col = company(co.id).collection(P.ATTENDANCE)
        val inRef = col.document("${ymd}_${me}_${PunchType.IN}")
        val ref = col.document("${ymd}_${me}_$type")
        if (ref.get(Source.SERVER).await().exists()) {
            throw HudhurException(if (type == PunchType.IN) Err.ALREADY_IN else Err.ALREADY_OUT)
        }
        if (type == PunchType.OUT && !inRef.get(Source.SERVER).await().exists()) {
            throw HudhurException(Err.NOT_CHECKED_IN)
        }

        if (member.deviceId == null) user(me).update("deviceId", deviceId).await()

        val data = hashMapOf<String, Any>(
            "uid" to me, "name" to member.name, "branchId" to member.branchId, "type" to type,
            "at" to FieldValue.serverTimestamp(), "ym" to TimeUtils.ym(today), "ymd" to ymd,
            "lat" to fix.lat, "lng" to fix.lng, "accuracyM" to fix.accuracyM,
            "remote" to member.allowRemote, "deviceId" to deviceId, "note" to "",
            "manual" to false, "by" to me,
        )
        ref.set(data).await()
        ref.get(Source.SERVER).await().toObject(Attendance::class.java)!!
    }

    suspend fun submitRequest(cid: String, name: String, type: String, fromYmd: Long, toYmd: Long, reason: String) = net {
        val me = uid ?: throw HudhurException(Err.BAD_LOGIN)
        company(cid).collection(P.REQUESTS).add(
            hashMapOf(
                "uid" to me, "name" to name, "type" to type, "fromYmd" to fromYmd, "toYmd" to toYmd,
                "reason" to reason, "status" to RequestStatus.PENDING, "managerNote" to "",
                "createdAt" to FieldValue.serverTimestamp(), "decidedAt" to null,
            ),
        ).await()
    }

    suspend fun cancelRequest(cid: String, id: String) = net {
        company(cid).collection(P.REQUESTS).document(id).delete().await()
    }

    // ───────────────────────────── manager actions ─────────────────────────────

    data class NewEmployee(
        val name: String, val username: String, val password: String, val employeeCode: String,
        val jobTitle: String, val phone: String, val branchId: String, val allowRemote: Boolean,
        val salary: Double,
    )

    suspend fun addEmployee(cid: String, e: NewEmployee): String = net {
        val co = company(cid).get(Source.SERVER).await().toObject(Company::class.java)!!
        if (co.employeeCount >= co.maxEmployees) throw HudhurException(Err.LIMIT_REACHED)
        val newUid = createAccount(e.username, e.password)
        val batch = db.batch()
        batch.set(
            user(newUid),
            hashMapOf(
                "companyId" to cid, "role" to Role.EMPLOYEE, "name" to e.name,
                "username" to e.username.trim().lowercase(), "employeeCode" to e.employeeCode,
                "jobTitle" to e.jobTitle, "phone" to e.phone, "branchId" to e.branchId,
                "allowRemote" to e.allowRemote, "active" to true, "deviceId" to null,
                "salary" to e.salary, "createdAt" to FieldValue.serverTimestamp(),
            ),
        )
        batch.update(company(cid), mapOf("employeeCount" to FieldValue.increment(1), "lastAdded" to newUid))
        batch.commit().await()
        newUid
    }

    /** Editable profile fields only; role / companyId / deviceId are protected by the rules. */
    suspend fun updateEmployee(uid: String, fields: Map<String, Any?>) = net {
        val allowed = setOf("name", "employeeCode", "jobTitle", "phone", "branchId", "allowRemote", "active", "salary")
        user(uid).update(fields.filterKeys { it in allowed }).await()
    }

    suspend fun resetDevice(uid: String) = net { user(uid).update("deviceId", null).await() }

    suspend fun removeEmployee(cid: String, uid: String) = net {
        val batch = db.batch()
        batch.delete(user(uid))
        batch.update(company(cid), mapOf("employeeCount" to FieldValue.increment(-1), "lastRemoved" to uid))
        batch.commit().await()
    }

    suspend fun saveBranch(cid: String, b: Branch) = net {
        val col = company(cid).collection(P.BRANCHES)
        val ref = if (b.id.isBlank()) col.document() else col.document(b.id)
        ref.set(
            hashMapOf(
                "name" to b.name, "lat" to b.lat, "lng" to b.lng, "cosLat" to Geo.cosLat(b.lat),
                "radiusM" to b.radiusM, "active" to b.active,
                "shift" to mapOf(
                    "start" to b.shift.start, "end" to b.shift.end, "graceMin" to b.shift.graceMin,
                    "weekendDays" to b.shift.weekendDays,
                ),
            ),
        ).await()
    }

    suspend fun deleteBranch(cid: String, id: String) = net {
        company(cid).collection(P.BRANCHES).document(id).delete().await()
    }

    suspend fun decideRequest(cid: String, req: EmployeeRequest, approve: Boolean, note: String) = net {
        val batch = db.batch()
        batch.update(
            company(cid).collection(P.REQUESTS).document(req.id),
            mapOf(
                "status" to if (approve) RequestStatus.APPROVED else RequestStatus.REJECTED,
                "managerNote" to note, "decidedAt" to FieldValue.serverTimestamp(),
            ),
        )
        if (approve && req.type == RequestType.DEVICE_CHANGE) batch.update(user(req.uid), "deviceId", null)
        batch.commit().await()
    }

    /** Manager correction, e.g. an employee forgot to punch. Always flagged as manual. */
    suspend fun manualPunch(cid: String, member: Member, type: String, at: java.time.ZonedDateTime, note: String) = net {
        val me = uid ?: throw HudhurException(Err.BAD_LOGIN)
        val date = at.toLocalDate()
        val ymd = TimeUtils.ymd(date)
        company(cid).collection(P.ATTENDANCE).document("${ymd}_${member.uid}_$type").set(
            hashMapOf(
                "uid" to member.uid, "name" to member.name, "branchId" to member.branchId, "type" to type,
                "at" to Timestamp(java.util.Date.from(at.toInstant())), "ym" to TimeUtils.ym(date), "ymd" to ymd,
                "lat" to 0.0, "lng" to 0.0, "accuracyM" to 0.0, "remote" to false, "deviceId" to "",
                "note" to note, "manual" to true, "by" to me,
            ),
        ).await()
    }

    suspend fun deletePunch(cid: String, id: String) = net {
        company(cid).collection(P.ATTENDANCE).document(id).delete().await()
    }

    suspend fun postAnnouncement(cid: String, title: String, body: String, by: String) = net {
        company(cid).collection(P.ANNOUNCEMENTS).add(
            hashMapOf("title" to title, "body" to body, "by" to by, "createdAt" to FieldValue.serverTimestamp()),
        ).await()
    }

    suspend fun deleteAnnouncement(cid: String, id: String) = net {
        company(cid).collection(P.ANNOUNCEMENTS).document(id).delete().await()
    }

    suspend fun updateCompanyProfile(cid: String, name: String, phone: String, tzOffsetMin: Long) = net {
        company(cid).update(mapOf("name" to name, "contactPhone" to phone, "tzOffsetMin" to tzOffsetMin)).await()
    }

    // ───────────────────────────── platform (vendor) actions ─────────────────────────────

    fun companiesFlow() = db.collection(P.COMPANIES).flow<Company>()
    fun paymentsFlow() = db.collection(P.PAYMENTS).orderBy("createdAt", Query.Direction.DESCENDING).limit(500).flow<Payment>()
    fun managersFlow() = db.collection(P.USERS).whereEqualTo("role", Role.MANAGER).flow<Member>()

    private fun addMonths(from: Timestamp?, months: Long): Timestamp {
        val base = maxOf(from?.toDate()?.time ?: 0L, System.currentTimeMillis())
        val cal = Calendar.getInstance().apply { timeInMillis = base; add(Calendar.MONTH, months.toInt()) }
        return Timestamp(cal.time)
    }

    suspend fun createCompany(
        name: String, phone: String, planKey: String, months: Long, tzOffsetMin: Long,
        managerName: String, managerUsername: String, managerPassword: String,
    ): String = net {
        val plan = Plans.byKey(planKey)
        val managerUid = createAccount(managerUsername, managerPassword)
        val ref = db.collection(P.COMPANIES).document()
        val batch = db.batch()
        batch.set(
            ref,
            hashMapOf(
                "name" to name, "status" to CompanyStatus.ACTIVE, "plan" to plan.key,
                "expiresAt" to addMonths(null, months), "maxEmployees" to plan.maxEmployees,
                "employeeCount" to 0L, "tzOffsetMin" to tzOffsetMin, "contactPhone" to phone,
                "createdAt" to FieldValue.serverTimestamp(), "lastAdded" to "", "lastRemoved" to "",
            ),
        )
        batch.set(
            user(managerUid),
            hashMapOf(
                "companyId" to ref.id, "role" to Role.MANAGER, "name" to managerName,
                "username" to managerUsername.trim().lowercase(), "employeeCode" to "", "jobTitle" to "",
                "phone" to phone, "branchId" to "", "allowRemote" to true, "active" to true,
                "deviceId" to null, "salary" to 0.0, "createdAt" to FieldValue.serverTimestamp(),
            ),
        )
        batch.commit().await()
        ref.id
    }

    suspend fun addManager(cid: String, name: String, username: String, password: String) = net {
        val newUid = createAccount(username, password)
        user(newUid).set(
            hashMapOf(
                "companyId" to cid, "role" to Role.MANAGER, "name" to name,
                "username" to username.trim().lowercase(), "employeeCode" to "", "jobTitle" to "",
                "phone" to "", "branchId" to "", "allowRemote" to true, "active" to true,
                "deviceId" to null, "salary" to 0.0, "createdAt" to FieldValue.serverTimestamp(),
            ),
        ).await()
    }

    suspend fun renewCompany(co: Company, planKey: String, months: Long, amount: Double, currency: String, note: String) = net {
        val plan = Plans.byKey(planKey)
        val batch = db.batch()
        batch.update(
            company(co.id),
            mapOf(
                "plan" to plan.key, "maxEmployees" to plan.maxEmployees,
                "expiresAt" to addMonths(co.expiresAt, months), "status" to CompanyStatus.ACTIVE,
            ),
        )
        batch.set(
            db.collection(P.PAYMENTS).document(),
            hashMapOf(
                "companyId" to co.id, "companyName" to co.name, "plan" to plan.key, "months" to months,
                "amount" to amount, "currency" to currency, "note" to note,
                "createdAt" to FieldValue.serverTimestamp(),
            ),
        )
        batch.commit().await()
    }

    suspend fun setCompanyStatus(cid: String, status: String) = net {
        company(cid).update("status", status).await()
    }

    suspend fun setCompanyLimit(cid: String, maxEmployees: Long) = net {
        company(cid).set(mapOf("maxEmployees" to maxEmployees), SetOptions.merge()).await()
    }

    suspend fun setMemberActive(uid: String, active: Boolean) = net { user(uid).update("active", active).await() }

    fun isPermissionDenied(e: Throwable) =
        e is FirebaseFirestoreException && e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
}
