import java.util.Properties

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Firebase web-app config: read from firebase.properties (repo root) or environment
// variables (FIREBASE_API_KEY / FIREBASE_APP_ID / FIREBASE_PROJECT_ID) in CI.
val fbProps = Properties().apply {
    // directory.properties is committed (the built-in directory project);
    // a local, git-ignored firebase.properties overrides it.
    for (name in listOf("directory.properties", "firebase.properties")) {
        val f = rootProject.file(name)
        if (f.exists()) f.inputStream().use { load(it) }
    }
}
fun fb(key: String, env: String): String =
    (fbProps.getProperty(key) ?: System.getenv(env) ?: "").trim().replace("\"", "")

android {
    namespace = "com.hudhur.core"
    compileSdk = 35
    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
        buildConfigField("String", "FB_API_KEY", "\"${fb("apiKey", "FIREBASE_API_KEY")}\"")
        buildConfigField("String", "FB_APP_ID", "\"${fb("appId", "FIREBASE_APP_ID")}\"")
        buildConfigField("String", "FB_PROJECT_ID", "\"${fb("projectId", "FIREBASE_PROJECT_ID")}\"")
        buildConfigField("String", "FB_DB_URL", "\"${fb("databaseURL", "FIREBASE_DATABASE_URL")}\"")
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    api(libs.androidx.core.ktx)
    api(libs.androidx.activity.compose)
    api(libs.androidx.lifecycle.runtime)
    api(libs.androidx.lifecycle.viewmodel)
    api(libs.androidx.navigation.compose)
    api(libs.androidx.biometric)
    api(platform(libs.compose.bom))
    api(libs.compose.ui)
    api(libs.compose.ui.tooling.preview)
    api(libs.compose.material3)
    api(libs.compose.icons)
    api(platform(libs.firebase.bom))
    api(libs.firebase.auth)
    api(libs.firebase.database)
    api(libs.work.runtime)
    api(libs.documentfile)
    api(libs.fragment)
    api(libs.play.location)
    api(libs.coroutines.play)
}
