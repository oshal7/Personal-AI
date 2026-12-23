package com.personalai.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeTest {

    @Test
    fun `text is readable on every background it is used on`() {
        for ((name, colors) in listOf("dark" to DarkColors, "light" to LightColors)) {
            for ((text, background) in pairs(colors)) {
                assertTrue("$name: $text on $background is ${contrast(text, background)}", contrast(text, background) >= 4.5)
            }
        }
        assertTrue(contrast(Color.White, RecordRed) >= 4.5)
    }

    private fun pairs(c: ColorScheme): List<Pair<Color, Color>> {
        val surfaces = listOf(c.surface, c.background, c.surfaceVariant, c.surfaceContainerLow, c.surfaceContainer, c.surfaceContainerHigh, c.surfaceContainerHighest)
        return surfaces.flatMap { surface -> listOf(c.onSurface, c.onSurfaceVariant, c.primary, c.error).map { it to surface } } + listOf(
            c.onPrimary to c.primary,
            c.onPrimaryContainer to c.primaryContainer,
            c.onSecondaryContainer to c.secondaryContainer,
            c.onSurface to c.userBubble,
            c.onSurfaceVariant to c.userBubble,
            c.primary to c.secondaryContainer,
            c.onTertiaryContainer to c.tertiaryContainer,
            c.onErrorContainer to c.errorContainer,
            c.onError to c.error,
        )
    }

    private fun contrast(a: Color, b: Color): Double {
        val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
        return (light + 0.05) / (dark + 0.05)
    }
}
