package com.hudhur.shell

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** AES-256-GCM, the company id as associated data: same format as shell/backup.js. */
object BackupCrypto {
    fun encrypt(keyB64: String, cid: String, plain: ByteArray, iv: ByteArray = ByteArray(12).also { SecureRandom().nextBytes(it) }): Pair<ByteArray, ByteArray> {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(Base64.getDecoder().decode(keyB64), "AES"), GCMParameterSpec(128, iv))
        c.updateAAD(cid.toByteArray())
        return iv to c.doFinal(plain)
    }

    fun decrypt(keyB64: String, cid: String, iv: ByteArray, data: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(Base64.getDecoder().decode(keyB64), "AES"), GCMParameterSpec(128, iv))
        c.updateAAD(cid.toByteArray())
        return c.doFinal(data)
    }
}

object Backups {
    private const val KEEP_PRIVATE = 30
    private const val KEEP_PUBLIC = 14
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("basma_backups", Context.MODE_PRIVATE)
    private fun safe(s: String) = s.replace(Regex("[\\\\/:*?\"<>|\\n\\r\\t]"), "_").trim().ifEmpty { "company" }.take(60)
    private fun dir(ctx: Context, cid: String) = File(ctx.filesDir, "backups/${safe(cid)}").apply { mkdirs() }

    fun last(ctx: Context, cid: String) = prefs(ctx).getLong("last_$cid", 0L)

    /** Saves one backup file: in the app (last 30) and in Download/Basma (last 14). */
    @Synchronized
    fun save(ctx: Context, cid: String, name: String, text: String): String? = runCatching {
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(Date())
        val fileName = "basma-${safe(name)}-$stamp.basma"
        val d = dir(ctx, cid)
        File(d, fileName).writeText(text)
        d.listFiles()!!.sortedByDescending { it.name }.drop(KEEP_PRIVATE).forEach { it.delete() }
        runCatching { savePublic(ctx, safe(name), fileName, text) }
        prefs(ctx).edit().putLong("last_$cid", System.currentTimeMillis()).apply()
        "Download/Basma/${safe(name)}/$fileName"
    }.getOrNull()

    private fun savePublic(ctx: Context, folder: String, fileName: String, text: String) {
        if (Build.VERSION.SDK_INT >= 29) {
            val rel = "${Environment.DIRECTORY_DOWNLOADS}/Basma/$folder/"
            val cr = ctx.contentResolver
            val uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
                put(MediaStore.Downloads.RELATIVE_PATH, rel)
            }) ?: return
            cr.openOutputStream(uri)!!.use { it.write(text.toByteArray()) }
            // keep only the newest files this app wrote in that folder
            val found = mutableListOf<Pair<Long, String>>()
            cr.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME),
                "${MediaStore.Downloads.RELATIVE_PATH}=?", arrayOf(rel), null
            )?.use { c -> while (c.moveToNext()) found += c.getLong(0) to c.getString(1) }
            found.sortedByDescending { it.second }.drop(KEEP_PUBLIC).forEach { (id, _) ->
                runCatching { cr.delete(android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id), null, null) }
            }
        } else {
            val d = File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "Basma/$folder").apply { mkdirs() }
            File(d, fileName).writeText(text)
            d.listFiles()!!.sortedByDescending { it.name }.drop(KEEP_PUBLIC).forEach { it.delete() }
        }
    }

    fun share(ctx: Context, cid: String) {
        val f = dir(ctx, cid).listFiles()?.maxByOrNull { it.name }
        if (f == null) { Toast.makeText(ctx, "لا توجد نسخة بعد — اضغط «نسخ احتياطي الآن»", Toast.LENGTH_LONG).show(); return }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".backups", f)
        val send = Intent(Intent.ACTION_SEND).setType("application/octet-stream")
            .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(send, "مشاركة النسخة الاحتياطية"))
    }

    fun setJobs(ctx: Context, json: String) {
        prefs(ctx).edit().putString("jobs", json).apply()
        BackupWorker.schedule(ctx)
    }

    fun jobs(ctx: Context): JSONArray = runCatching { JSONArray(prefs(ctx).getString("jobs", "[]")) }.getOrDefault(JSONArray())

    // ------------- background backup over the Firebase REST API -------------
    private fun http(url: String, body: String? = null): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 20000; c.readTimeout = 60000
        if (body != null) {
            c.requestMethod = "POST"; c.doOutput = true
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        if (c.responseCode !in 200..299) throw IllegalStateException("HTTP ${c.responseCode}")
        return c.inputStream.use { it.readBytes().decodeToString() }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun idToken(job: JSONObject): String? {
        val key = job.optString("apiKey")
        val refresh = job.optString("refreshToken").takeIf { it.isNotEmpty() && it != "null" }
        val email = job.optString("email").takeIf { it.isNotEmpty() && it != "null" }
        return when {
            refresh != null -> JSONObject(http("https://securetoken.googleapis.com/v1/token?key=$key", "grant_type=refresh_token&refresh_token=${enc(refresh)}")).getString("id_token")
            email != null -> JSONObject(http("https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=$key",
                "email=${enc(email)}&password=${enc(job.optString("password"))}&returnSecureToken=true")).getString("idToken")
            else -> null
        }
    }

    fun runJob(ctx: Context, job: JSONObject) {
        val cid = job.getString("cid")
        val token = idToken(job)
        val base = job.getString("dbUrl").trimEnd('/')
        val path = job.optString("path").trim('/')
        val url = "$base/${if (path.isEmpty()) "" else "$path"}.json" + (token?.let { "?auth=${enc(it)}" } ?: "")
        val body = http(url)
        if (body == "null") throw IllegalStateException("empty")
        val (iv, data) = BackupCrypto.encrypt(job.getString("key"), cid, body.toByteArray())
        val b = Base64.getEncoder()
        val file = JSONObject().put("format", "basma-backup").put("v", 1).put("cid", cid).put("name", job.optString("name"))
            .put("createdAt", System.currentTimeMillis()).put("iv", b.encodeToString(iv)).put("data", b.encodeToString(data))
        save(ctx, cid, job.optString("name", cid), file.toString())
    }
}

class BackupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val jobs = Backups.jobs(applicationContext)
        var failed = false
        for (i in 0 until jobs.length()) {
            val job = jobs.getJSONObject(i)
            if (System.currentTimeMillis() - Backups.last(applicationContext, job.optString("cid")) < 12 * 3600_000L) continue
            if (runCatching { Backups.runJob(applicationContext, job) }.isFailure) failed = true
        }
        if (failed && runAttemptCount < 3) Result.retry() else Result.success()
    }

    companion object {
        fun schedule(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<BackupWorker>(24, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("basma-daily-backup", ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}
