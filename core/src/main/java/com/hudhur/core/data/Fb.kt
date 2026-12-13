package com.hudhur.core.data

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import com.hudhur.core.BuildConfig
import org.json.JSONObject

/** A Firebase web-app config, as shown in Firebase Console → Project settings → Your apps. */
data class FbConfig(
    val apiKey: String,
    val appId: String,
    val projectId: String,
    val databaseURL: String,
    val authDomain: String = "",
    val storageBucket: String = "",
    val messagingSenderId: String = "",
) {
    val valid get() = apiKey.isNotBlank() && appId.isNotBlank() && projectId.isNotBlank() && databaseURL.startsWith("https://")

    fun toMap(): Map<String, Any> = mapOf(
        "apiKey" to apiKey, "appId" to appId, "projectId" to projectId, "databaseURL" to databaseURL,
        "authDomain" to authDomain, "storageBucket" to storageBucket, "messagingSenderId" to messagingSenderId,
    )

    fun toJson(): String = JSONObject(toMap()).toString()

    companion object {
        fun fromMap(m: Map<*, *>?): FbConfig? {
            if (m == null) return null
            fun g(k: String) = (m[k] as? String)?.trim().orEmpty()
            return FbConfig(g("apiKey"), g("appId"), g("projectId"), g("databaseURL"), g("authDomain"), g("storageBucket"), g("messagingSenderId"))
                .takeIf { it.valid }
        }

        fun fromJson(s: String?): FbConfig? = runCatching { fromMap(JSONObject(s ?: return null).toMap()) }.getOrNull()

        /**
         * Accepts either JSON or the JavaScript snippet Firebase Console shows
         * (`const firebaseConfig = { apiKey: "...", ... };`).
         */
        fun parseLoose(text: String): FbConfig? {
            val keys = listOf("apiKey", "appId", "projectId", "databaseURL", "authDomain", "storageBucket", "messagingSenderId")
            val m = keys.associateWith { k ->
                Regex("""["']?$k["']?\s*:\s*["']([^"']+)["']""").find(text)?.groupValues?.get(1).orEmpty()
            }
            var cfg = fromMap(m)
            // Older projects don't print databaseURL: derive the default one.
            if (cfg == null && m["apiKey"]!!.isNotBlank() && m["projectId"]!!.isNotBlank() && m["appId"]!!.isNotBlank()) {
                cfg = fromMap(m + ("databaseURL" to "https://${m["projectId"]}-default-rtdb.firebaseio.com"))
            }
            return cfg
        }
    }
}

fun JSONObject.toMap(): Map<String, Any?> = keys().asSequence().associateWith { k ->
    jsonValue(get(k))
}

private fun jsonValue(v: Any?): Any? = when (v) {
    is JSONObject -> v.toMap()
    is org.json.JSONArray -> (0 until v.length()).map { jsonValue(v.get(it)) }
    org.json.JSONObject.NULL -> null
    else -> v
}

/** Builds and caches FirebaseApp instances for the directory and for each company project. */
object Fb {
    const val EMAIL_DOMAIN = "basma.app"
    private val persistenceSet = mutableSetOf<String>()

    fun email(username: String) = "${username.trim().lowercase()}@$EMAIL_DOMAIN"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("basma_fb", Context.MODE_PRIVATE)

    /** Directory project: built into the APK (GitHub secrets) or pasted once in the app. */
    fun directoryConfig(ctx: Context): FbConfig? {
        val built = FbConfig(
            BuildConfig.FB_API_KEY, BuildConfig.FB_APP_ID, BuildConfig.FB_PROJECT_ID,
            BuildConfig.FB_DB_URL.ifBlank { if (BuildConfig.FB_PROJECT_ID.isBlank()) "" else "https://${BuildConfig.FB_PROJECT_ID}-default-rtdb.firebaseio.com" },
        )
        if (built.valid) return built
        return FbConfig.fromJson(prefs(ctx).getString("dir_cfg", null))
    }

    fun saveDirectoryConfig(ctx: Context, cfg: FbConfig) = prefs(ctx).edit().putString("dir_cfg", cfg.toJson()).apply()
    fun clearDirectoryConfig(ctx: Context) = prefs(ctx).edit().remove("dir_cfg").apply()
    fun directoryBuiltIn() = BuildConfig.FB_API_KEY.isNotBlank()

    fun app(ctx: Context, cfg: FbConfig, name: String = "p_" + cfg.projectId): FirebaseApp {
        FirebaseApp.getApps(ctx).firstOrNull { it.name == name }?.let { existing ->
            if (existing.options.apiKey == cfg.apiKey && existing.options.applicationId == cfg.appId) return existing
            runCatching { existing.delete() }
        }
        val opts = FirebaseOptions.Builder()
            .setApiKey(cfg.apiKey).setApplicationId(cfg.appId).setProjectId(cfg.projectId)
            .setDatabaseUrl(cfg.databaseURL)
            .apply { if (cfg.storageBucket.isNotBlank()) setStorageBucket(cfg.storageBucket) }
            .apply { if (cfg.messagingSenderId.isNotBlank()) setGcmSenderId(cfg.messagingSenderId) }
            .build()
        return FirebaseApp.initializeApp(ctx.applicationContext, opts, name)
    }

    /** Offline persistence = a continuous local copy of everything this phone has synced. */
    fun db(app: FirebaseApp, persist: Boolean = true): FirebaseDatabase {
        val db = FirebaseDatabase.getInstance(app)
        if (persist && persistenceSet.add(app.name)) {
            runCatching { db.setPersistenceEnabled(true); db.setPersistenceCacheSizeBytes(100L * 1024 * 1024) }
        }
        return db
    }

    fun auth(app: FirebaseApp): FirebaseAuth = FirebaseAuth.getInstance(app)

    /** Short-lived extra app used to create accounts without signing the current user out. */
    fun temp(ctx: Context, cfg: FbConfig): FirebaseApp = app(ctx, cfg, "tmp_" + System.nanoTime())
}
