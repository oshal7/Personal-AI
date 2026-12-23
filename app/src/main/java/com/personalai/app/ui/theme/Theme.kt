package com.personalai.app.ui.theme

import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import com.personalai.app.PersonalAiApplication
import com.personalai.app.domain.model.ThemeMode

// Every color that Material components use is set in both schemes. Any left out would fall back to
// Material's own purple and pink, which don't go with these.

internal val DarkColors = darkColorScheme(
    primary = Color(0xFFB4AEFF),
    onPrimary = Color(0xFF1B1464),
    primaryContainer = Color(0xFF3A3480),
    onPrimaryContainer = Color(0xFFE4E0FF),
    inversePrimary = Color(0xFF4F46E5),
    secondary = Color(0xFF5EDDCB),
    onSecondary = Color(0xFF00201C),
    secondaryContainer = Color(0xFF34314F),
    onSecondaryContainer = Color(0xFFE4E0FF),
    tertiary = Color(0xFFFFB59B),
    onTertiary = Color(0xFF4A1C08),
    tertiaryContainer = Color(0xFF45302A),
    onTertiaryContainer = Color(0xFFFFDBCD),
    background = Color(0xFF121218),
    onBackground = Color(0xFFE7E6EC),
    surface = Color(0xFF121218),
    onSurface = Color(0xFFE7E6EC),
    surfaceVariant = Color(0xFF24242E),
    onSurfaceVariant = Color(0xFFC3C1CE),
    surfaceTint = Color(0xFFB4AEFF),
    inverseSurface = Color(0xFFE7E6EC),
    inverseOnSurface = Color(0xFF2A2A33),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF4F2326),
    onErrorContainer = Color(0xFFFFDAD6),
    outline = Color(0xFF7E7C8C),
    outlineVariant = Color(0xFF42414F),
    surfaceBright = Color(0xFF383842),
    surfaceDim = Color(0xFF121218),
    surfaceContainerLowest = Color(0xFF0D0D12),
    surfaceContainerLow = Color(0xFF1A1A22),
    surfaceContainer = Color(0xFF1D1D26),
    surfaceContainerHigh = Color(0xFF26262F),
    surfaceContainerHighest = Color(0xFF24242E),
)

internal val LightColors = lightColorScheme(
    primary = Color(0xFF4F46E5),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE4E0FF),
    onPrimaryContainer = Color(0xFF1F1668),
    inversePrimary = Color(0xFFB4AEFF),
    secondary = Color(0xFF0F766E),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE4E0FA),
    onSecondaryContainer = Color(0xFF2A2745),
    tertiary = Color(0xFFA63F16),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFE6DC),
    onTertiaryContainer = Color(0xFF5A2209),
    background = Color(0xFFFAF9FE),
    onBackground = Color(0xFF1B1B22),
    surface = Color(0xFFFAF9FE),
    onSurface = Color(0xFF1B1B22),
    surfaceVariant = Color(0xFFEEECF7),
    onSurfaceVariant = Color(0xFF49454F),
    surfaceTint = Color(0xFF4F46E5),
    inverseSurface = Color(0xFF303038),
    inverseOnSurface = Color(0xFFF3F1F9),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFE0DC),
    onErrorContainer = Color(0xFF5C1210),
    outline = Color(0xFF7D7A89),
    outlineVariant = Color(0xFFD3D0DE),
    surfaceBright = Color(0xFFFAF9FE),
    surfaceDim = Color(0xFFDCDAE4),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF5F3FB),
    surfaceContainer = Color(0xFFF1EFF9),
    surfaceContainerHigh = Color(0xFFF1EFF9),
    surfaceContainerHighest = Color(0xFFEEECF7),
)

/** Bubble color for the user's own messages — distinct from [ColorScheme.surfaceVariant], which replies use. */
val ColorScheme.userBubble: Color get() = secondaryContainer

/** The stop button. Red in both themes, as on any recorder; the theme's error color is pink in the dark. */
val RecordRed = Color(0xFFD32F2F)

@Composable
fun PersonalAITheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) DarkColors else LightColors, shapes = PersonalAiShapes, content = content)
}

/** Shows [content] in the theme chosen in the settings, drawing behind the system bars on every Android version. */
fun ComponentActivity.setThemedContent(content: @Composable () -> Unit) {
    enableEdgeToEdge()
    val preferences = (application as PersonalAiApplication).userPreferences
    setContent {
        // Nothing is drawn until the choice is read, so the wrong theme never flashes by.
        val mode by remember { preferences.themeMode }.collectAsState(initial = null)
        val isDark = when (mode) {
            null -> return@setContent
            ThemeMode.SYSTEM -> isSystemInDarkTheme()
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
        }
        LaunchedEffect(isDark) {
            // The clock and battery icons must contrast with the app, also when the phone's theme differs.
            val bars = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT) { isDark }
            enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        }
        PersonalAITheme(isDark, content)
    }
}
