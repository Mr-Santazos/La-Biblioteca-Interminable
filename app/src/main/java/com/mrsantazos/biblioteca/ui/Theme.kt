package com.mrsantazos.biblioteca.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mrsantazos.biblioteca.R

// El ámbar (tertiary) se reserva para los juegos repetidos: así saltan a la vista.
private val Dark = darkColorScheme(
    primary = Color(0xFF5CD6FF),
    onPrimary = Color(0xFF00293A),
    primaryContainer = Color(0xFFC2187A),
    onPrimaryContainer = Color(0xFFFFFFFF),
    secondary = Color(0xFFFF5CB4),
    onSecondary = Color(0xFF3D0024),
    secondaryContainer = Color(0xFF55208F),
    onSecondaryContainer = Color(0xFFFFE3F4),
    tertiary = Color(0xFFFFC23D),
    onTertiary = Color(0xFF2C1D00),
    tertiaryContainer = Color(0xFF4A3608),
    onTertiaryContainer = Color(0xFFFFE4AE),
    error = Color(0xFFFF8A80),
    onError = Color(0xFF4A0005),
    background = Color(0xFF0A0B0F),
    onBackground = Color(0xFFF4F0FF),
    surface = Color(0xFF0A0B0F),
    onSurface = Color(0xFFF4F0FF),
    surfaceVariant = Color(0xFF261C3D),
    onSurfaceVariant = Color(0xFFBDB4D4),
    surfaceContainerLow = Color(0xFF120F1C),
    surfaceContainer = Color(0xFF171226),
    surfaceContainerHigh = Color(0xFF201934),
    surfaceContainerHighest = Color(0xFF2B2145),
    outline = Color(0xFF8A7DAB),
    outlineVariant = Color(0xFF43306B),
)

private val Light = lightColorScheme(
    primary = Color(0xFF6A22B8),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD01B84),
    onPrimaryContainer = Color(0xFFFFFFFF),
    secondary = Color(0xFFC2187A),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE9D7FF),
    onSecondaryContainer = Color(0xFF35106B),
    tertiary = Color(0xFF8A5A00),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFE1A8),
    onTertiaryContainer = Color(0xFF3A2600),
    background = Color(0xFFFAF7FF),
    onBackground = Color(0xFF1D1430),
    surface = Color(0xFFFAF7FF),
    onSurface = Color(0xFF1D1430),
    surfaceVariant = Color(0xFFE8E0F4),
    onSurfaceVariant = Color(0xFF564A6E),
    surfaceContainerLow = Color(0xFFF5F0FC),
    surfaceContainer = Color(0xFFF1EAFB),
    surfaceContainerHigh = Color(0xFFEBE2F8),
    surfaceContainerHighest = Color(0xFFE3D8F3),
    outline = Color(0xFF7D6F98),
    outlineVariant = Color(0xFFD3C4EA),
)

/** La letra del logo, también para los títulos. Licencia en licenses/RacingSansOne-OFL.txt. */
internal val TitleFont = FontFamily(Font(R.font.racing_sans_one))

private val base = Typography()
/** Para las cifras. */
internal val NumberStyle = base.titleLarge.copy(fontFamily = TitleFont, fontSize = 24.sp)

private val Type = base.copy(
    headlineMedium = base.headlineMedium.copy(fontFamily = TitleFont),
    headlineSmall = base.headlineSmall.copy(fontFamily = TitleFont),
    titleLarge = base.titleLarge.copy(fontFamily = TitleFont),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
)

/** «small» es la de los filtros, que quedan redondos. */
private val Rounded = Shapes(small = RoundedCornerShape(16.dp), medium = RoundedCornerShape(16.dp))

@Composable
fun BibliotecaTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) Dark else Light, typography = Type, shapes = Rounded, content = content)
}
