package com.hudhur.seller

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.google.firebase.FirebaseApp
import com.google.firebase.database.FirebaseDatabase
import com.hudhur.core.backup.Backup
import com.hudhur.core.data.Accounts
import com.hudhur.core.data.AppError
import com.hudhur.core.data.Fb
import com.hudhur.core.data.FbConfig
import com.hudhur.core.data.Node
import com.hudhur.core.data.Store
import com.hudhur.core.data.add
import com.hudhur.core.data.asNode
import com.hudhur.core.data.children
import com.hudhur.core.data.del
import com.hudhur.core.data.l
import com.hudhur.core.data.n
import com.hudhur.core.data.node
import com.hudhur.core.data.patch
import com.hudhur.core.data.put
import com.hudhur.core.data.read
import com.hudhur.core.data.s
import com.hudhur.core.logic.T
import kotlinx.coroutines.tasks.await
import java.io.File

/** The old seller.js constants. */
const val YEAR_PRICE = 100
const val YEAR_DAYS = 365
val INDUSTRIES = listOf("فروع وتوزيع" to "🏭 فروع وتوزيع", "مطاعم" to "🍽️ مطاعم", "عيادات ومستشفيات" to "🏥 عيادات ومستشفيات",
    "مدارس" to "🏫 مدارس", "مقاولات" to "🏗️ مقاولات", "أخرى" to "📁 أخرى")
val EMOJIS = listOf("🏭", "📦", "🏗️", "🏬", "🏢", "🏪", "🗄️", "📋", "🍽️", "🏥", "🏫", "🏦", "🏨", "🏛️", "🏟️", "🏠")

data class Company(val id: String, val copy: Node, val status: String, val empCount: Int) {
    val info get() = copy.n("info")
    val expiresAt get() = info.l("expiresAt")
    val name get() = info.s("nameAr").ifBlank { "شركة" }
    val shared get() = info.s("hosting") != "dedicated"
    val statusText get() = when (status) { "active" -> "✅ نشطة"; "suspended" -> "⛔ معلّقة"; else -> "❌ منتهية" }
}

data class NewCompany(
    val nameAr: String, val nameEn: String, val logo: String, val industry: String, val adminPin: String,
    val adminEmail: String, val adminPhone: String, val shared: Boolean, val cfg: FbConfig?,
    val ciFrom: String, val ciTo: String, val coFrom: String, val coTo: String, val warehouses: List<String>,
)

/**
 * The seller works in the central directory project (seller/…, directory/…).
 * Each company lives in its own Firebase project; the seller reaches it with a
 * per-company service account (role 'seller' in companies/{cid}/members).
 */
class SellerModel(val ctx: Context, val dirApp: FirebaseApp) {
    val db: FirebaseDatabase = Fb.db(dirApp)
    val uid: String get() = Fb.auth(dirApp).currentUser?.uid ?: throw AppError("انتهت الجلسة — سجّل الدخول من جديد")
    val store = Store(ctx, "basma_seller")
    fun ref(p: String) = db.getReference("seller/$p")
    private val dirCfg get() = Fb.directoryConfig(ctx)!!

    var companies by mutableStateOf<Map<String, Company>>(emptyMap())

    private fun statusOf(info: Node): String {
        val exp = info.l("expiresAt")
        return when {
            info.s("status") == "suspended" -> "suspended"
            exp > 0 && exp < System.currentTimeMillis() -> "expired"
            else -> "active"
        }
    }

    suspend fun loadAll() {
        val old = companies
        companies = ref("companies").node().children().associate { (id, c) ->
            id to Company(id, c, statusOf(c.n("info")), old[id]?.empCount ?: c.n("info").l("empCount").toInt())
        }
    }

    fun cfgOf(c: Company): FbConfig = FbConfig.fromMap(c.info["tenantConfig"] as? Map<*, *>) ?: dirCfg

    /** Signed-in database of the company's own project. */
    suspend fun tenant(c: Company): FirebaseDatabase {
        if (c.shared) return db
        val app = Fb.app(ctx, cfgOf(c), "sv_${c.id}")
        val auth = Fb.auth(app)
        val creds = c.copy.n("sellerCreds")
        if (creds.s("email").isBlank()) throw AppError("لا توجد بيانات وصول محفوظة لهذه الشركة")
        if (auth.currentUser?.email != creds.s("email")) {
            auth.signOut(); auth.signInWithEmailAndPassword(creds.s("email"), creds.s("password")).await()
        }
        return Fb.db(app, persist = false)
    }

    private suspend fun tRef(c: Company, p: String) = tenant(c).getReference("companies/${c.id}/$p")

    /** Applies a patch to the company's info both in its project and in the seller's copy. */
    private suspend fun patchInfo(c: Company, patch: Map<String, Any?>) {
        tRef(c, "info").patch(patch)
        ref("companies/${c.id}/info").patch(patch)
    }

    suspend fun refreshLiveCounts() {
        val upd = companies.toMutableMap()
        for (c in companies.values) runCatching {
            val n = tRef(c, "employees").node().values.count { it.asNode().s("status") == "approved" }
            upd[c.id] = c.copy(empCount = n)
            runCatching { ref("companies/${c.id}/info/empCount").put(n) }
        }
        companies = upd
    }

    suspend fun mrr(): Long {
        val start = java.time.LocalDate.parse(T.dateStr()).withDayOfMonth(1).toString()
        return ref("transactions").node().children().filter { (_, t) -> t.s("dateStr") >= start || t.l("date") >= java.time.LocalDate.parse(start).atStartOfDay(T.zone).toInstant().toEpochMilli() }
            .sumOf { it.second.l("amount") }
    }

    // ---------- create company (createCompany + seedTenantCompanyDoc) ----------
    suspend fun createCompany(f: NewCompany, progress: (String) -> Unit): Pair<String, MgrCreds> {
        val dir = dirCfg
        val shared = f.shared || f.cfg == null || f.cfg.projectId == dir.projectId
        val cfg = if (shared) dir else f.cfg!!
        val cid = "c" + System.currentTimeMillis() + (1..5).map { "abcdefghijklmnopqrstuvwxyz0123456789".random() }.joinToString("")
        val now = System.currentTimeMillis()
        val expiresAt = now + YEAR_DAYS * 86_400_000L
        val backupKey = Backup.newKey()
        val info = mapOf(
            "nameAr" to f.nameAr, "nameEn" to f.nameEn, "logo" to f.logo, "industry" to f.industry, "plan" to "yearly",
            "hosting" to if (shared) "shared" else "dedicated", "maxEmployees" to 999999, "expiresAt" to expiresAt, "status" to "active",
            "adminEmail" to f.adminEmail, "adminPhone" to f.adminPhone, "createdAt" to now,
        )
        val settings = mapOf("checkIn" to mapOf("from" to f.ciFrom, "to" to f.ciTo), "checkOut" to mapOf("from" to f.coFrom, "to" to f.coTo))

        // 1) seller's own record first, so a half-finished company can be completed with "sync"
        progress("جاري إنشاء الشركة...")
        val copy = mutableMapOf<String, Any?>("info" to info + mapOf("tenantConfig" to cfg.toMap(), "adminPinCopy" to f.adminPin),
            "settings" to settings, "warehouses" to f.warehouses.ifEmpty { listOf("الفرع الرئيسي") }, "backupKey" to backupKey)
        if (!shared) copy["sellerCreds"] = mapOf("email" to "seller-$cid@${Fb.EMAIL_DOMAIN}", "password" to Accounts.genPassword(20))
        ref("companies/$cid").put(copy)
        loadAll()
        val c = companies[cid]!!

        // 2) the seller's service account in the company's project, then the data
        if (!shared) {
            progress("جاري تجهيز مشروع الشركة...")
            val cr = c.copy.n("sellerCreds")
            Accounts.createProjectUser(ctx, cfg, cr.s("email"), cr.s("password"))
        }
        seed(c)

        // 3) the manager's account (directory + company project)
        progress("جاري إنشاء حساب دخول المدير...")
        val creds = newManager(c)

        ref("transactions").add(mapOf("companyId" to cid, "companyName" to f.nameAr, "plan" to "yearly", "amount" to YEAR_PRICE,
            "dateStr" to T.dateStr(), "date" to System.currentTimeMillis(), "note" to "اشتراك 📅 سنة كاملة"))
        ref("notifications").add(mapOf("type" to "new_company", "message" to "تم إنشاء شركة جديدة: ${f.nameAr}", "timestamp" to T.iso(), "read" to false))
        loadAll()
        return cid to creds
    }

    /** Claims the company in its project and writes info/settings/vault/branches (only if it is empty). */
    private suspend fun seed(c: Company): Boolean {
        val t = tenant(c)
        val base = t.getReference("companies/${c.id}")
        val me = Fb.auth(if (c.shared) dirApp else t.app).currentUser!!.uid
        if (base.child("members/$me/role").read().value != "seller") {
            runCatching { base.child("members/$me").put(mapOf("role" to "seller")) }
                .onFailure { throw AppError("لا يمكن الوصول لبيانات هذه الشركة في مشروعها (الشركة مسجّلة بحساب آخر)") }
        }
        if (base.child("info").read().exists()) return false
        val info = c.info.filterKeys { it != "tenantConfig" && it != "adminPinCopy" && it != "managerPassword" && it != "empCount" }
        val upd = mutableMapOf<String, Any?>("info" to info, "settings" to c.copy["settings"],
            "vault" to mapOf("adminPin" to c.info.s("adminPinCopy").ifBlank { "1234" }, "backupKey" to c.copy.s("backupKey")))
        val whs = (c.copy["warehouses"] as? List<*>)?.map { it.toString() }?.ifEmpty { null } ?: listOf("الفرع الرئيسي")
        for (w in whs) upd["warehouses/" + base.child("warehouses").push().key] = mapOf("name" to w, "pin" to "1234", "active" to true)
        base.patch(upd)
        return true
    }

    data class MgrCreds(val username: String, val password: String)

    /** New manager login; the previous one (if any) is switched off everywhere. */
    private suspend fun newManager(c: Company): MgrCreds {
        val cfg = cfgOf(c)
        val username = Accounts.genUsername(c.info.s("nameEn"), c.info.s("nameAr"))
        val password = Accounts.genPassword()
        val (dirUid, tUid) = Accounts.createAccount(ctx, cfg, "managers", username, password, mapOf("companyId" to c.id, "companyName" to c.name))
        tRef(c, "members/$tUid").put(mapOf("role" to "manager"))
        val oldT = c.info.s("managerUid"); val oldD = c.info.s("managerDirUid")
        if (oldT.isNotBlank() && oldT != tUid) runCatching { tRef(c, "members/$oldT").del() }
        if (oldD.isNotBlank() && oldD != dirUid) runCatching { db.getReference("directory/managers/$oldD/active").put(false) }
        tRef(c, "info").patch(mapOf("managerUsername" to username, "managerUid" to tUid))
        ref("companies/${c.id}/info").patch(mapOf("managerUsername" to username, "managerPassword" to password, "managerUid" to tUid, "managerDirUid" to dirUid))
        return MgrCreds(username, password)
    }

    suspend fun resetManagerCredentials(cid: String): MgrCreds { val r = newManager(companies[cid]!!); loadAll(); return r }

    suspend fun renew(cid: String) {
        val c = companies[cid]!!
        val base = if (c.expiresAt > System.currentTimeMillis()) c.expiresAt else System.currentTimeMillis()
        val exp = base + YEAR_DAYS * 86_400_000L
        patchInfo(c, mapOf("expiresAt" to exp, "status" to "active", "plan" to "yearly"))
        ref("transactions").add(mapOf("companyId" to cid, "companyName" to c.name, "plan" to "yearly", "amount" to YEAR_PRICE,
            "dateStr" to T.dateStr(), "date" to System.currentTimeMillis(), "note" to "تجديد اشتراك — 📅 سنة كاملة"))
        loadAll()
    }

    suspend fun setStatus(cid: String, status: String) { patchInfo(companies[cid]!!, mapOf("status" to status)); loadAll() }

    suspend fun resetAdminPin(cid: String, pin: String) {
        val c = companies[cid]!!
        tRef(c, "vault/adminPin").put(pin)
        ref("companies/$cid/info/adminPinCopy").put(pin)
    }

    /** syncTenantData(): fills an empty company project from the seller's copy. */
    suspend fun sync(cid: String): Boolean {
        val c = companies[cid]!!
        val seeded = seed(c)
        if (c.info.s("managerUid").isBlank()) newManager(c)
        loadAll(); return seeded
    }

    suspend fun deleteCompany(cid: String, progress: (String) -> Unit) {
        val c = companies[cid]!!
        progress("جاري حفظ نسخة أخيرة...")
        runCatching { backup(c) }
        progress("جاري حذف بيانات الشركة...")
        runCatching { tenant(c).getReference("companies/$cid").del() }
        progress("جاري إيقاف حسابات الدخول...")
        for (kind in listOf("managers", "employees")) runCatching {
            db.getReference("directory/$kind").node().children().filter { it.second.s("companyId") == cid }
                .forEach { (u, _) -> db.getReference("directory/$kind/$u/active").put(false) }
        }
        ref("companies/$cid").del()
        loadAll()
    }

    // ---------- backups ----------
    private suspend fun keyOf(c: Company): String =
        c.copy.s("backupKey").ifBlank { (tRef(c, "vault/backupKey").read().value as? String).orEmpty() }
            .ifBlank { throw AppError("لا يوجد مفتاح نسخ لهذه الشركة") }

    suspend fun backup(c: Company): File {
        val key = keyOf(c)
        if (c.copy.s("backupKey").isBlank()) ref("companies/${c.id}/backupKey").put(key)
        return Backup.backupNow(ctx, tenant(c), c.id, "seller", key)
    }

    /** Backs up every company; returns (ok, failed names). */
    suspend fun backupAll(): Pair<Int, List<String>> {
        var ok = 0; val bad = mutableListOf<String>()
        for (c in companies.values) runCatching { backup(c) }.onSuccess { ok++ }.onFailure { bad += c.name }
        store.putLong("last_all_backup", System.currentTimeMillis())
        return ok to bad
    }

    suspend fun open(cid: String, bytes: ByteArray) = Backup.decrypt(bytes, keyOf(companies[cid]!!), cid)

    suspend fun restore(cid: String, data: Node) {
        val c = companies[cid]!!
        runCatching { backup(c) }
        Backup.restore(tenant(c), cid, data)
    }
}

class SellerBackupWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result = runCatching {
        val app = Accounts.directoryApp(applicationContext)
        if (Fb.auth(app).currentUser == null) return Result.success()
        val m = SellerModel(applicationContext, app)
        m.loadAll()
        val (_, bad) = m.backupAll()
        if (bad.isNotEmpty()) runCatching {
            m.ref("notifications").add(mapOf("type" to "backup", "message" to "تعذّر النسخ اليومي لـ: " + bad.joinToString("، "), "timestamp" to T.iso(), "read" to false))
        }
        Result.success()
    }.getOrElse { Result.retry() }
}
