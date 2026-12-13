package com.hudhur.core.data

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.hudhur.core.BuildConfig

/**
 * Firebase is initialised from code (no google-services.json / plugin needed), so the
 * same three APKs work with any Firebase project: put the Web-app config in
 * firebase.properties or in GitHub secrets. Everything used fits the free Spark plan.
 */
object HudhurFirebase {
    private const val CREATOR_APP = "hudhur-creator"
    const val USERNAME_DOMAIN = "hudhur.app"

    val isConfigured: Boolean
        get() = BuildConfig.FB_API_KEY.isNotBlank() && BuildConfig.FB_APP_ID.isNotBlank() &&
            BuildConfig.FB_PROJECT_ID.isNotBlank()

    private fun options() = FirebaseOptions.Builder()
        .setApiKey(BuildConfig.FB_API_KEY)
        .setApplicationId(BuildConfig.FB_APP_ID)
        .setProjectId(BuildConfig.FB_PROJECT_ID)
        .build()

    fun init(context: Context) {
        if (!isConfigured) return
        if (FirebaseApp.getApps(context).none { it.name == FirebaseApp.DEFAULT_APP_NAME }) {
            FirebaseApp.initializeApp(context, options())
        }
        if (FirebaseApp.getApps(context).none { it.name == CREATOR_APP }) {
            FirebaseApp.initializeApp(context, options(), CREATOR_APP)
        }
    }

    val auth: FirebaseAuth get() = FirebaseAuth.getInstance()
    val db: FirebaseFirestore get() = FirebaseFirestore.getInstance()

    /**
     * A second, isolated Auth instance used to create accounts for other people without
     * signing the current manager/admin out. (No paid Cloud Functions needed.)
     */
    val creatorAuth: FirebaseAuth get() = FirebaseAuth.getInstance(FirebaseApp.getInstance(CREATOR_APP))

    /** "ahmed" -> "ahmed@hudhur.app"; real e-mails pass through unchanged. */
    fun loginEmail(usernameOrEmail: String): String {
        val v = usernameOrEmail.trim().lowercase()
        return if ('@' in v) v else "$v@$USERNAME_DOMAIN"
    }
}
