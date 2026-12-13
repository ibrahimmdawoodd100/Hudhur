package com.hudhur.manager

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.google.firebase.FirebaseApp
import com.google.firebase.database.DatabaseReference
import com.hudhur.core.backup.Backup
import com.hudhur.core.data.Accounts
import com.hudhur.core.data.AppError
import com.hudhur.core.data.Fb
import com.hudhur.core.data.Node
import com.hudhur.core.data.Store
import com.hudhur.core.data.add
import com.hudhur.core.data.asNode
import com.hudhur.core.data.children
import com.hudhur.core.data.del
import com.hudhur.core.data.list
import com.hudhur.core.data.node
import com.hudhur.core.data.patch
import com.hudhur.core.data.put
import com.hudhur.core.data.read
import com.hudhur.core.data.s
import com.hudhur.core.logic.T
import java.security.SecureRandom

/** The signed-in manager: COMPANY_ID / DB / COMPANY_INFO / ALL_EMPLOYEES / ALL_WAREHOUSES. */
class MgrModel(val ctx: Context, val app: FirebaseApp, val cid: String, val dirUid: String) {
    val db = Fb.db(app)
    val store = Store(ctx, "basma_manager")
    fun ref(p: String): DatabaseReference = db.getReference("companies/$cid/$p")

    var info by mutableStateOf<Node>(emptyMap())
    var employees by mutableStateOf<Map<String, Node>>(emptyMap())
    var warehouses by mutableStateOf<Map<String, Node>>(emptyMap())

    val companyName get() = info.s("nameAr").ifBlank { info.s("name") }.ifBlank { "الشركة" }
    val approved get() = employees.filter { it.value.s("status") == "approved" }
    fun empName(eid: String) = employees[eid]?.s("name").orEmpty()

    suspend fun loadInfo() { info = ref("info").node() }
    suspend fun loadAll() {
        warehouses = ref("warehouses").list().toMap()
        employees = ref("employees").list().toMap()
    }
    suspend fun loadEmployees() { employees = ref("employees").list().toMap() }

    /** checkSubscriptionBlocked() */
    fun blocked(): Triple<String, String, String>? {
        if (info.s("status") == "suspended") return Triple("⛔", "الاشتراك موقوف مؤقتًا", "تم إيقاف اشتراك شركتك مؤقتًا. يرجى التواصل مع المورّد لمعرفة السبب أو استئناف الخدمة.")
        val exp = (info["expiresAt"] as? Number)?.toLong() ?: 0L
        if (exp > 0 && exp < System.currentTimeMillis())
            return Triple("⏰", "انتهت صلاحية الاشتراك", "انتهت مدة اشتراك شركتك بتاريخ ${T.dateMs(exp)}. يرجى التواصل مع المورّد للتجديد.")
        return null
    }

    /** Admin PIN: the protected vault first, then the old info/adminPin. */
    suspend fun adminPin(): String {
        val v = runCatching { ref("vault/adminPin").read().value }.getOrNull()
        if (v != null) return v.toString()
        return info["adminPin"]?.toString() ?: runCatching { ref("info/adminPin").read().value?.toString() }.getOrNull() ?: ""
    }

    suspend fun notifyEmp(eid: String, type: String, message: String) {
        ref("notifications/$eid").add(mapOf("type" to type, "message" to message, "timestamp" to T.iso(), "read" to false))
    }

    // ── employee accounts (createEmployeeDirectoryAccount) ───────────────
    fun genEmpUsername(name: String, empId: String): String {
        val src = empId.ifBlank { name }.ifBlank { "emp" }
        val base = src.lowercase().replace(Regex("[^a-z0-9]"), "").take(10).ifEmpty { "emp" }
        return base + (1000 + SecureRandom().nextInt(9000))
    }

    data class Creds(val username: String, val password: String)

    suspend fun createEmployeeAccount(eid: String, name: String, empId: String): Creds {
        val cfg = Store(ctx).tenantConfig ?: throw AppError("إعدادات الشركة غير محفوظة — سجّل الدخول من جديد")
        val username = genEmpUsername(name, empId)
        val password = Accounts.genPassword()
        val (_, tUid) = Accounts.createAccount(ctx, cfg, "employees", username, password, mapOf(
            "managerUid" to dirUid, "companyId" to cid, "companyName" to info.s("nameAr"), "employeeId" to eid,
        ))
        ref("members/$tUid").put(mapOf("role" to "employee", "employeeId" to eid, "createdAt" to System.currentTimeMillis()))
        return Creds(username, password)
    }

    suspend fun addEmployee(name: String, empId: String, role: String, whId: String, salary: Double, deduction: Double): Creds {
        if (name.isBlank() || empId.isBlank() || role.isBlank() || whId.isBlank()) throw AppError("يرجى ملء جميع الحقول")
        val existing = ref("employees").orderByChild("empId").equalTo(empId).read()
        if (existing.exists()) throw AppError("رقم الموظف مستخدم مسبقاً")
        val r = ref("employees").push()
        r.put(mapOf(
            "name" to name, "empId" to empId, "role" to role, "warehouseId" to whId, "warehouseName" to (warehouses[whId]?.s("name") ?: ""),
            "salary" to salary, "deductionPercent" to deduction, "status" to "pending_activation", "createdAt" to System.currentTimeMillis(),
        ))
        val c = createEmployeeAccount(r.key!!, name, empId)
        loadEmployees()
        return c
    }

    suspend fun resetBio(eid: String): Creds {
        val e = employees[eid] ?: throw AppError("الموظف غير موجود")
        ref("employees/$eid").patch(mapOf("credId" to null, "deviceFingerprint" to null, "status" to "pending_activation"))
        val c = createEmployeeAccount(eid, e.s("name"), e.s("empId"))
        loadEmployees()
        return c
    }

    /** doDeleteEmp(): the whole cascade, plus the employee's logins and device bindings. */
    suspend fun deleteEmployee(eid: String, progress: (String) -> Unit) {
        suspend fun byEmp(node: String) {
            val keys = ref(node).orderByChild("empId").equalTo(eid).list().map { it.first }
            if (keys.isNotEmpty()) ref(node).patch(keys.associateWith { null })
        }
        progress("حذف بيانات الموظف... (10%)"); ref("employees/$eid").del()
        progress("حذف السجلات... (25%)"); byEmp("records")
        progress("حذف سجل اليوم... (40%)"); ref("today/$eid").del()
        progress("حذف الإشعارات... (55%)"); ref("notifications/$eid").del()
        progress("حذف الأعذار... (65%)"); byEmp("excuses")
        progress("حذف الإجازات... (75%)"); byEmp("leaves")
        progress("حذف الرسائل... (88%)"); byEmp("private_messages")
        progress("حذف المهام... (94%)"); byEmp("missions")
        progress("إلغاء صلاحيات الدخول... (98%)")
        runCatching {
            val mem = ref("members").orderByChild("employeeId").equalTo(eid).list().map { it.first }
            if (mem.isNotEmpty()) ref("members").patch(mem.associateWith { null })
            val devs = ref("devices").read().value.asNode().filterValues { it == eid }.keys
            if (devs.isNotEmpty()) ref("devices").patch(devs.associateWith { null })
            ref("deviceBypassRequests/$eid").del(); ref("todayPartialLeave/$eid").del(); ref("partialLeaveRecords/$eid").del()
        }
        progress("اكتمل الحذف (100%)")
        loadAll()
    }

    // ── backups ──────────────────────────────────────────────────────────
    suspend fun backupKey(): String {
        val k = ref("vault/backupKey").read().value as? String
        if (!k.isNullOrBlank()) return k
        val n = Backup.newKey()
        ref("vault/backupKey").put(n)
        return n
    }

    suspend fun backupNow() = Backup.backupNow(ctx, db, cid, "manager", backupKey())

    fun keepAllSynced() { runCatching { db.getReference("companies/$cid").keepSynced(true) } }
}

/** Daily encrypted backup of the company onto this phone (and the chosen folder). */
class ManagerBackupWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val st = Store(applicationContext)
        val cfg = st.tenantConfig ?: return Result.success()
        val cid = st.companyId ?: return Result.success()
        val app = Fb.app(applicationContext, cfg)
        if (Fb.auth(app).currentUser == null) return Result.success()
        return runCatching {
            val key = Fb.db(app).getReference("companies/$cid/vault/backupKey").read().value as? String ?: return Result.retry()
            Backup.backupNow(applicationContext, Fb.db(app), cid, "manager-auto", key)
            Result.success()
        }.getOrElse { Result.retry() }
    }
}

fun Node.sortedByNewest(): List<Pair<String, Node>> = children().sortedByDescending { (it.second["createdAt"] as? Number)?.toLong() ?: 0L }
