package com.hudhur.core.data

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.database.DatabaseException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom

class AppError(msg: String) : Exception(msg)

/** Arabic message for any error, in the tone of the old apps. */
fun Throwable.userMessage(): String {
    val m = message.orEmpty()
    return when {
        this is AppError -> m
        this is FirebaseAuthInvalidCredentialsException || this is FirebaseAuthInvalidUserException ->
            "اسم المستخدم أو الرقم السري غير صحيح"
        this is FirebaseAuthUserCollisionException -> "اسم المستخدم مستخدم مسبقاً — حاول مجدداً"
        this is FirebaseNetworkException || this is TimeoutCancellationException -> "فشل الاتصال — تحقق من الإنترنت"
        m.contains("Permission denied", true) || m.contains("permission_denied", true) ->
            "لا توجد صلاحية لهذه العملية (قد يكون الاشتراك متوقفاً)"
        this is FirebaseAuthException -> "خطأ في الدخول: ${errorCode}"
        this is DatabaseException -> "خطأ في قاعدة البيانات: $m"
        else -> "خطأ: " + m.ifBlank { javaClass.simpleName }
    }
}

/** What the central directory says about a username. */
data class DirRecord(val uid: String, val node: Node) {
    val companyId get() = node.s("companyId")
    val companyName get() = node.s("companyName")
    val employeeId get() = node.s("employeeId")
    val tenantConfig get() = FbConfig.fromMap(node["tenantConfig"] as? Map<*, *>)
}

object Accounts {
    private val rnd = SecureRandom()

    // Same generators as the old apps.
    fun genUsername(a: String?, b: String?): String {
        val base = (a?.ifBlank { null } ?: b?.ifBlank { null } ?: "co").lowercase().replace(Regex("[^a-z0-9]"), "").take(10).ifEmpty { "co" }
        return base + (1000 + rnd.nextInt(9000))
    }

    fun genPassword(len: Int = 8): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz23456789"
        return (1..len).map { chars[rnd.nextInt(chars.length)] }.joinToString("")
    }

    fun directoryApp(ctx: Context): FirebaseApp {
        val cfg = Fb.directoryConfig(ctx) ?: throw AppError("لم يتم إعداد الاتصال بالدليل المركزي بعد")
        return Fb.app(ctx, cfg, "directory")
    }

    /** Step 1 of every login: username/password against the shared directory project. */
    suspend fun directoryLogin(ctx: Context, username: String, password: String, kind: String): DirRecord {
        val app = directoryApp(ctx)
        val auth = Fb.auth(app)
        val cred = auth.signInWithEmailAndPassword(Fb.email(username), password).await()
        val uid = cred.user!!.uid
        val rec = Fb.db(app, persist = false).getReference("directory/$kind/$uid").node()
        if (rec.isEmpty() || rec.b("active") == false) {
            auth.signOut()
            throw AppError(if (kind == "managers") "الحساب غير موجود أو معطّل — تواصل مع المورّد" else "الحساب غير موجود أو معطّل — تواصل مع مديرك")
        }
        return DirRecord(uid, rec)
    }

    /** Step 2: sign in to the company's own Firebase project with the same credentials. */
    suspend fun tenantLogin(ctx: Context, cfg: FbConfig, companyId: String, email: String, password: String): Pair<FirebaseApp, Node> {
        val app = Fb.app(ctx, cfg)
        val auth = Fb.auth(app)
        if (auth.currentUser?.email != email) {
            auth.signOut()
            auth.signInWithEmailAndPassword(email, password).await()
        }
        val uid = auth.currentUser!!.uid
        val member = Fb.db(app).getReference("companies/$companyId/members/$uid").node()
        return app to member
    }

    /**
     * Creates a username/password in the directory (with its pointer record) and the
     * same credentials in the company's project. Returns (directoryUid, companyUid).
     */
    suspend fun createAccount(
        ctx: Context, tenantCfg: FbConfig, kind: String, username: String, password: String, record: Map<String, Any?>,
    ): Pair<String, String> {
        val dirCfg = Fb.directoryConfig(ctx) ?: throw AppError("لم يتم إعداد الاتصال بالدليل المركزي بعد")
        val email = Fb.email(username)
        val dirTmp = Fb.temp(ctx, dirCfg)
        try {
            val dirUid = Fb.auth(dirTmp).createUserWithEmailAndPassword(email, password).await().user!!.uid
            Fb.db(dirTmp, persist = false).getReference("directory/$kind/$dirUid")
                .put(record + mapOf("username" to username, "tenantConfig" to tenantCfg.toMap(), "createdAt" to SERVER_TS, "active" to true))
            if (tenantCfg.projectId == dirCfg.projectId) return dirUid to dirUid
            val tTmp = Fb.temp(ctx, tenantCfg)
            try {
                val tUid = Fb.auth(tTmp).createUserWithEmailAndPassword(email, password).await().user!!.uid
                return dirUid to tUid
            } finally { runCatching { tTmp.delete() } }
        } finally { runCatching { dirTmp.delete() } }
    }

    /** Creates a login in one project only (used for the seller's service account in each company). */
    suspend fun createProjectUser(ctx: Context, cfg: FbConfig, email: String, password: String): String {
        val tmp = Fb.temp(ctx, cfg)
        try { return Fb.auth(tmp).createUserWithEmailAndPassword(email, password).await().user!!.uid }
        finally { runCatching { tmp.delete() } }
    }
}

/** Small per-app key/value store (the old localStorage). */
class Store(ctx: Context, name: String = "basma_session") {
    private val p = ctx.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)
    operator fun get(k: String): String? = p.getString(k, null)
    operator fun set(k: String, v: String?) { p.edit().apply { if (v == null) remove(k) else putString(k, v) }.apply() }
    fun long(k: String) = p.getLong(k, 0L)
    fun putLong(k: String, v: Long) = p.edit().putLong(k, v).apply()
    fun clear() = p.edit().clear().apply()

    var tenantConfig: FbConfig?
        get() = FbConfig.fromJson(this["tenant_cfg"])
        set(v) { this["tenant_cfg"] = v?.toJson() }
    var companyId: String?
        get() = this["tenant_company_id"]
        set(v) { this["tenant_company_id"] = v }

    /** Random per-install device id (the old ap_device_id). */
    val deviceId: String
        get() = this["ap_device_id"] ?: java.util.UUID.randomUUID().toString().also { this["ap_device_id"] = it }
}
