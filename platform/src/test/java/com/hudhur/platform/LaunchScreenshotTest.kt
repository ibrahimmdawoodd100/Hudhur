package com.hudhur.platform

import androidx.test.core.app.ActivityScenario
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Launches the real activity (no emulator needed) and saves a screenshot of the first screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi-night")
class LaunchScreenshotTest {
    @Test
    fun launchesArabic() = shot("ar", "platform_ar")

    @Test
    fun launchesEnglish() = shot("en", "platform_en")

    private fun shot(lang: String, name: String) {
        java.util.Locale.setDefault(java.util.Locale.forLanguageTag(lang))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            Thread.sleep(500)
            scenario.onActivity { it.window.decorView.rootView.captureRoboImage("../docs/screenshots/$name.png") }
        }
    }
}
