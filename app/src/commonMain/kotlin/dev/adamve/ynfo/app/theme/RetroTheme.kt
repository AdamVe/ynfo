// Retro terminal theme - black CRT with cyan phosphor.
package dev.adamve.ynfo.app.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

data class RetroPalette(
    val background: Color = Color(0xFF020607),
    val panel: Color = Color(0xFF041013),
    val gridLine: Color = Color(0xFF0B2A30),
    val cyan: Color = Color(0xFF00E5FF),
    val cyanDim: Color = Color(0xFF3A8A96),
    val text: Color = Color(0xFFB9F6FD),
    val ok: Color = Color(0xFF3DFFA7),
    val warning: Color = Color(0xFFFFC245),
    val critical: Color = Color(0xFFFF3D71),
    val unavailable: Color = Color(0xFF4A5B5E),
)

val LocalRetroPalette = staticCompositionLocalOf { RetroPalette() }

private val retroType =
    Typography(
        displaySmall =
            TextStyle(
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 26.sp,
                letterSpacing = 6.sp,
            ),
        titleLarge =
            TextStyle(
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
                letterSpacing = 3.sp,
            ),
        titleMedium =
            TextStyle(
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                letterSpacing = 2.sp,
            ),
        bodyLarge = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp),
        bodyMedium = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
        bodySmall = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
        labelSmall =
            TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                letterSpacing = 2.sp,
                fontWeight = FontWeight.Bold,
            ),
    )

@Composable
fun RetroTheme(content: @Composable () -> Unit) {
    // The look is fixed dark; isSystemInDarkTheme kept to silence lint-only usage.
    @Suppress("UNUSED_EXPRESSION")
    isSystemInDarkTheme()
    val palette = RetroPalette()
    MaterialTheme(
        colorScheme =
            darkColorScheme(
                primary = palette.cyan,
                onPrimary = Color.Black,
                secondary = palette.cyanDim,
                background = palette.background,
                onBackground = palette.text,
                surface = palette.panel,
                onSurface = palette.text,
                error = palette.critical,
                onError = Color.Black,
                outline = palette.gridLine,
            ),
        typography = retroType,
        content = {
            CompositionLocalProvider(LocalRetroPalette provides palette) {
                content()
            }
        },
    )
}

/** Sharp corners everywhere - no rounded modern UI in this terminal. */
val RetroShape =
    androidx.compose.foundation.shape
        .RoundedCornerShape(androidx.compose.foundation.shape.ZeroCornerSize)
