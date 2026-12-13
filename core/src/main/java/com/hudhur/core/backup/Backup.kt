package com.hudhur.core.backup

import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.documentfile.provider.DocumentFile
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.WorkManager
import com.google.firebase.database.FirebaseDatabase
import com.hudhur.core.data.AppError
import com.hudhur.core.data.Node
import com.hudhur.core.data.asNode
import com.hudhur.core.data.node
import com.hudhur.core.data.put
import com.hudhur.core.data.s
import com.hudhur.core.data.toMap
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class BackupHeader(val cid: String, val companyName: String, val createdAt: Long, val by: String) {
    fun json() = JSONObject(mapOf("v" to 1, "app" to "basma", "cid" to cid, "companyName" to companyName, "createdAt" to createdAt, "by" to by)).toString()
}

/**
 * Encrypted company backups.
 *
 * File = "BASMABK1" | header length | header JSON (company id, name, date) | IV | AES-256-GCM(gzip(JSON)).
 * The key is random per company and lives only in that company's protected vault
 * (manager + seller) — so a file can be opened only with its own company's key,
 * and the header (with the company id) is authenticated: changing it breaks the file.
 */
object Backup {
    private val MAGIC = "BASMABK1".toByteArray()
    /** Everything the manager may restore (info/vault/members stay under the seller's control). */
    val RESTORABLE = listOf(
        "settings", "warehouses", "employees", "devices", "today", "records", "notifications", "excuses", "leaves",
        "missions", "todayPartialLeave", "partialLeaveRecords", "private_messages", "deviceBypassRequests",
    )

    fun newKey(): String = Base64.encodeToString(ByteArray(32).also { SecureRandom().nextBytes(it) }, Base64.NO_WRAP)

    fun encrypt(h: BackupHeader, keyB64: String, data: Node): ByteArray {
        val header = h.json().toByteArray()
        val plain = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(toJson(data).toString().toByteArray()) } }.toByteArray()
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key(keyB64), "AES"), GCMParameterSpec(128, iv))
        c.updateAAD(MAGIC); c.updateAAD(header)
        val ct = c.doFinal(plain)
        return ByteBuffer.allocate(MAGIC.size + 4 + header.size + iv.size + ct.size)
            .put(MAGIC).putInt(header.size).put(header).put(iv).put(ct).array()
    }

    fun header(bytes: ByteArray): BackupHeader {
        val b = ByteBuffer.wrap(bytes)
        val m = ByteArray(MAGIC.size).also { if (bytes.size < 20) throw AppError("الملف ليس نسخة احتياطية صالحة"); b.get(it) }
        if (!m.contentEquals(MAGIC)) throw AppError("الملف ليس نسخة احتياطية صالحة")
        val len = b.int
        if (len <= 0 || len > 10_000) throw AppError("الملف تالف")
        val j = JSONObject(String(ByteArray(len).also { b.get(it) }))
        return BackupHeader(j.optString("cid"), j.optString("companyName"), j.optLong("createdAt"), j.optString("by"))
    }

    /** Opens a backup; refuses files of another company even before trying to decrypt. */
    fun decrypt(bytes: ByteArray, keyB64: String, expectCid: String): Pair<BackupHeader, Node> {
        val h = header(bytes)
        if (h.cid != expectCid) throw AppError("⛔ هذه النسخة تخص شركة أخرى ولا يمكن استيرادها هنا")
        val b = ByteBuffer.wrap(bytes)
        b.position(MAGIC.size); val len = b.int
        val header = ByteArray(len).also { b.get(it) }
        val iv = ByteArray(12).also { b.get(it) }
        val ct = ByteArray(b.remaining()).also { b.get(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key(keyB64), "AES"), GCMParameterSpec(128, iv))
        c.updateAAD(MAGIC); c.updateAAD(header)
        val plain = try { c.doFinal(ct) } catch (e: AEADBadTagException) {
            throw AppError("⛔ لا يمكن فتح هذه النسخة: المفتاح لا يطابق أو الملف معدّل")
        }
        val json = GZIPInputStream(ByteArrayInputStream(plain)).use { String(it.readBytes()) }
        return h to JSONObject(json).toMap()
    }

    private fun key(b64: String): ByteArray = Base64.decode(b64, Base64.NO_WRAP).also {
        if (it.size != 32) throw AppError("مفتاح النسخ الاحتياطي غير صالح")
    }

    private fun toJson(v: Any?): Any = when (v) {
        null -> JSONObject.NULL
        is Map<*, *> -> JSONObject().also { o -> v.forEach { (k, x) -> o.put(k.toString(), toJson(x)) } }
        is List<*> -> JSONArray().also { a -> v.forEach { a.put(toJson(it)) } }
        else -> v
    }

    // ── on-device storage ─────────────────────────────────────────────
    fun dir(ctx: Context, cid: String) = File(ctx.filesDir, "backups/$cid").apply { mkdirs() }

    fun list(ctx: Context, cid: String): List<File> =
        dir(ctx, cid).listFiles { f -> f.name.endsWith(".bsm") }?.sortedByDescending { it.lastModified() } ?: emptyList()

    fun fileName(cid: String, createdAt: Long) =
        "basma-$cid-" + SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(Date(createdAt)) + ".bsm"

    /** Saves on the phone (keeps the last 30) and, if chosen, into the user's folder (e.g. Google Drive). */
    fun save(ctx: Context, cid: String, bytes: ByteArray, createdAt: Long): File {
        val f = File(dir(ctx, cid), fileName(cid, createdAt))
        f.writeBytes(bytes)
        list(ctx, cid).drop(30).forEach { it.delete() }
        folder(ctx)?.let { uri ->
            runCatching {
                val tree = DocumentFile.fromTreeUri(ctx, uri) ?: return@runCatching
                tree.findFile(f.name)?.delete()
                tree.createFile("application/octet-stream", f.name)?.uri?.let { out ->
                    ctx.contentResolver.openOutputStream(out)?.use { it.write(bytes) }
                }
            }
        }
        ctx.getSharedPreferences("basma_backup", 0).edit().putLong("last_$cid", createdAt).apply()
        return f
    }

    fun lastBackup(ctx: Context, cid: String) = ctx.getSharedPreferences("basma_backup", 0).getLong("last_$cid", 0L)

    fun folder(ctx: Context): Uri? = ctx.getSharedPreferences("basma_backup", 0).getString("folder", null)?.let(Uri::parse)
    fun setFolder(ctx: Context, uri: Uri?) {
        if (uri != null) runCatching {
            ctx.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        ctx.getSharedPreferences("basma_backup", 0).edit().putString("folder", uri?.toString()).apply()
    }

    // ── cloud ↔ file ──────────────────────────────────────────────────
    /** Reads the whole company (works offline from the local copy too). */
    suspend fun snapshot(db: FirebaseDatabase, cid: String): Node = db.getReference("companies/$cid").node()

    suspend fun backupNow(ctx: Context, db: FirebaseDatabase, cid: String, by: String, keyB64: String): File {
        val data = snapshot(db, cid).filterKeys { it != "vault" && it != "members" }
        if (data.isEmpty()) throw AppError("لا توجد بيانات للنسخ")
        val now = System.currentTimeMillis()
        val bytes = encrypt(BackupHeader(cid, data["info"].asNode().s("nameAr"), now, by), keyB64, data)
        return save(ctx, cid, bytes, now)
    }

    /** Replaces the restorable parts of the company with the backup's content. */
    suspend fun restore(db: FirebaseDatabase, cid: String, data: Node) {
        for (k in RESTORABLE) db.getReference("companies/$cid/$k").put(data[k])
    }

    // ── daily scheduling ──────────────────────────────────────────────
    fun schedule(ctx: Context, worker: Class<out CoroutineWorker>, tag: String) {
        val wm = WorkManager.getInstance(ctx)
        val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        wm.enqueueUniquePeriodicWork(
            "daily_$tag", ExistingPeriodicWorkPolicy.KEEP,
            androidx.work.PeriodicWorkRequest.Builder(worker, 1, TimeUnit.DAYS).setConstraints(net).addTag(tag).build(),
        )
    }

    fun runOnce(ctx: Context, worker: Class<out CoroutineWorker>, tag: String) {
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            "once_$tag", ExistingWorkPolicy.KEEP,
            androidx.work.OneTimeWorkRequest.Builder(worker).addTag(tag).build(),
        )
    }
}
