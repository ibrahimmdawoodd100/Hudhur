package com.hudhur.core.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

object Brand {
    val Emerald = Color(0xFF10B981)
    val EmeraldDark = Color(0xFF047857)
    val Indigo = Color(0xFF6366F1)
    val Amber = Color(0xFFF59E0B)
    val Rose = Color(0xFFF43F5E)
    val Sky = Color(0xFF0EA5E9)
    val Night = Color(0xFF0B1020)
    val NightSurface = Color(0xFF151B2E)
    val NightCard = Color(0xFF1C2440)
}

/** Each app gets its own accent so staff never confuse them on the home screen. */
enum class AppAccent(val color: Color) { EMPLOYEE(Brand.Emerald), MANAGER(Brand.Indigo), PLATFORM(Brand.Amber) }

private val shapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
)

@Composable
fun HudhurTheme(accent: AppAccent, dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val scheme = if (dark) {
        darkColorScheme(
            primary = accent.color,
            onPrimary = Color.White,
            secondary = Brand.Sky,
            tertiary = Brand.Amber,
            error = Brand.Rose,
            background = Brand.Night,
            surface = Brand.NightSurface,
            surfaceVariant = Brand.NightCard,
            surfaceContainer = Brand.NightSurface,
            surfaceContainerHigh = Brand.NightCard,
            onBackground = Color(0xFFE7EAF3),
            onSurface = Color(0xFFE7EAF3),
            onSurfaceVariant = Color(0xFF9AA3BF),
            outline = Color(0xFF2B3557),
        )
    } else {
        lightColorScheme(
            primary = accent.color,
            onPrimary = Color.White,
            secondary = Brand.Sky,
            tertiary = Brand.Amber,
            error = Brand.Rose,
            background = Color(0xFFF5F7FB),
            surface = Color.White,
            surfaceVariant = Color(0xFFEEF1F8),
            onSurfaceVariant = Color(0xFF5B6582),
            outline = Color(0xFFD5DAE7),
        )
    }
    MaterialTheme(colorScheme = scheme, shapes = shapes, content = content)
}
