plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
}

// Builds the app pages from web/original (the old app) — see tools/build_web.py.
tasks.register<Exec>("buildWebPages") {
    inputs.dir("web/original")
    inputs.file("tools/build_web.py")
    outputs.dir("web/build")
    commandLine("python3", "tools/build_web.py")
}
