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
import com.mrsantazos.biblioteca.R

// El ámbar (tertiary) se reserva para los juegos repetidos: así saltan a la vista.
private val Dark = darkColorScheme(
    primary = Color(0xFF8CC9D6),
    onPrimary = Color(0xFF07323C),
    primaryContainer = Color(0xFF1D4A56),
    onPrimaryContainer = Color(0xFFCBEAF1),
    secondaryContainer = Color(0xFF24505C),
    onSecondaryContainer = Color(0xFFD5EDF2),
    tertiary = Color(0xFFE3A93C),
    onTertiary = Color(0xFF2C1D00),
    tertiaryContainer = Color(0xFF4A3608),
    onTertiaryContainer = Color(0xFFFBE0A9),
    background = Color(0xFF101B22),
    onBackground = Color(0xFFF0E9DB),
    surface = Color(0xFF101B22),
    onSurface = Color(0xFFF0E9DB),
    surfaceVariant = Color(0xFF22323B),
    onSurfaceVariant = Color(0xFFB4C0C4),
    surfaceContainerLow = Color(0xFF16242C),
    surfaceContainer = Color(0xFF1A2932),
    surfaceContainerHigh = Color(0xFF22323B),
    surfaceContainerHighest = Color(0xFF2B3C46),
    outline = Color(0xFF7C8B91),
    outlineVariant = Color(0xFF354650),
)

private val Light = lightColorScheme(
    primary = Color(0xFF1C5F6E),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC8E6ED),
    onPrimaryContainer = Color(0xFF06343F),
    secondaryContainer = Color(0xFFCFE5EA),
    onSecondaryContainer = Color(0xFF0F3A45),
    tertiary = Color(0xFF8A5A00),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE1A8),
    onTertiaryContainer = Color(0xFF3A2600),
    background = Color(0xFFF5F6F4),
    onBackground = Color(0xFF17252C),
    surface = Color(0xFFF5F6F4),
    onSurface = Color(0xFF17252C),
    surfaceVariant = Color(0xFFDDE4E5),
    onSurfaceVariant = Color(0xFF47575E),
    surfaceContainerLow = Color(0xFFEEF1F0),
    surfaceContainer = Color(0xFFE8ECEC),
    surfaceContainerHigh = Color(0xFFE1E7E7),
    surfaceContainerHighest = Color(0xFFD9E0E1),
    outline = Color(0xFF6E7D83),
    outlineVariant = Color(0xFFC2CCCF),
)

/** Para los títulos y el logo. Licencia en licenses/YoungSerif-OFL.txt. */
internal val TitleFont = FontFamily(Font(R.font.young_serif))

private val base = Typography()
/** Para las cifras, porque las de [TitleFont] tienen alturas distintas. */
internal val NumberStyle = base.titleLarge.copy(fontWeight = FontWeight.Bold)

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
