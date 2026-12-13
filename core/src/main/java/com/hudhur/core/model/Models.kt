package com.hudhur.core.model

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.Exclude

/** Roles stored in users/{uid}.role. Platform admins live in platformAdmins/{uid}. */
object Role {
    const val MANAGER = "manager"
    const val EMPLOYEE = "employee"
}

object CompanyStatus {
    const val ACTIVE = "active"
    const val SUSPENDED = "suspended"
}

/** companies/{companyId} */
data class Company(
    @DocumentId var id: String = "",
    var name: String = "",
    var status: String = CompanyStatus.ACTIVE,
    var plan: String = "trial",
    var expiresAt: Timestamp? = null,
    var maxEmployees: Long = 10,
    var employeeCount: Long = 0,
    /** Minutes east of UTC used for local day boundaries (e.g. Riyadh = 180). */
    var tzOffsetMin: Long = 180,
    var contactPhone: String = "",
    var createdAt: Timestamp? = null,
    var lastAdded: String = "",
    var lastRemoved: String = "",
) {
    @get:Exclude
    val isExpired: Boolean
        get() = expiresAt?.let { it.toDate().time < System.currentTimeMillis() } ?: true

    @get:Exclude
    val isUsable: Boolean
        get() = status == CompanyStatus.ACTIVE && !isExpired
}

/** users/{uid} – membership + profile. Written only by managers / platform admins. */
data class Member(
    @DocumentId var uid: String = "",
    var companyId: String = "",
    var role: String = Role.EMPLOYEE,
    var name: String = "",
    var username: String = "",
    var employeeCode: String = "",
    var jobTitle: String = "",
    var phone: String = "",
    var branchId: String = "",
    /** Field staff may check in anywhere (still GPS-stamped). */
    var allowRemote: Boolean = false,
    var active: Boolean = true,
    /** Device bound on first check-in; only a manager can clear it. */
    var deviceId: String? = null,
    var salary: Double = 0.0,
    var createdAt: Timestamp? = null,
)

data class Shift(
    var start: String = "08:00",
    var end: String = "16:00",
    var graceMin: Long = 10,
    /** ISO weekdays that are off (5 = Friday, 6 = Saturday). */
    var weekendDays: List<Long> = listOf(5, 6),
)

/** companies/{cid}/branches/{branchId} */
data class Branch(
    @DocumentId var id: String = "",
    var name: String = "",
    var lat: Double = 0.0,
    var lng: Double = 0.0,
    var cosLat: Double = 1.0,
    var radiusM: Double = 150.0,
    var active: Boolean = true,
    var shift: Shift = Shift(),
)

object PunchType {
    const val IN = "in"
    const val OUT = "out"
}

/**
 * companies/{cid}/attendance/{ymd}_{uid}_{type}
 * `at`, `ymd` and the document id are verified against server time by the security rules,
 * so a punch can never be back-dated or duplicated.
 */
data class Attendance(
    @DocumentId var id: String = "",
    var uid: String = "",
    var name: String = "",
    var branchId: String = "",
    var type: String = PunchType.IN,
    var at: Timestamp? = null,
    var ym: Long = 0,
    var ymd: Long = 0,
    var lat: Double = 0.0,
    var lng: Double = 0.0,
    var accuracyM: Double = 0.0,
    var remote: Boolean = false,
    var deviceId: String = "",
    var note: String = "",
    /** true when a manager entered/corrected this punch by hand. */
    var manual: Boolean = false,
    var by: String = "",
)

object RequestType {
    const val LEAVE = "leave"
    const val PERMISSION = "permission"
    const val EXCUSE = "excuse"
    const val DEVICE_CHANGE = "device_change"
    val all = listOf(LEAVE, PERMISSION, EXCUSE, DEVICE_CHANGE)
}

object RequestStatus {
    const val PENDING = "pending"
    const val APPROVED = "approved"
    const val REJECTED = "rejected"
}

/** companies/{cid}/requests/{id} */
data class EmployeeRequest(
    @DocumentId var id: String = "",
    var uid: String = "",
    var name: String = "",
    var type: String = RequestType.LEAVE,
    var fromYmd: Long = 0,
    var toYmd: Long = 0,
    var reason: String = "",
    var status: String = RequestStatus.PENDING,
    var managerNote: String = "",
    var createdAt: Timestamp? = null,
    var decidedAt: Timestamp? = null,
)

/** companies/{cid}/announcements/{id} */
data class Announcement(
    @DocumentId var id: String = "",
    var title: String = "",
    var body: String = "",
    var by: String = "",
    var createdAt: Timestamp? = null,
)

/** payments/{id} – platform revenue ledger (platform admins only). */
data class Payment(
    @DocumentId var id: String = "",
    var companyId: String = "",
    var companyName: String = "",
    var plan: String = "",
    var months: Long = 1,
    var amount: Double = 0.0,
    var currency: String = "USD",
    var note: String = "",
    var createdAt: Timestamp? = null,
)

data class Plan(val key: String, val maxEmployees: Long, val monthlyPrice: Double)

object Plans {
    val all = listOf(
        Plan("trial", 10, 0.0),
        Plan("basic", 25, 19.0),
        Plan("pro", 100, 49.0),
        Plan("enterprise", 1000, 199.0),
    )
    fun byKey(key: String) = all.firstOrNull { it.key == key } ?: all.first()
}
