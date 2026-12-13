package de.clickshift.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Orange = Color(0xFFFF6A00)
val OrangeDark = Color(0xFFB34A00)
val Teal = Color(0xFF00BFA6)
val Ok = Color(0xFF34C759)
val Wait = Color(0xFFFFB020)
val Off = Color(0xFF6B6F78)
val Bad = Color(0xFFFF453A)

private val colors = darkColorScheme(
    primary = Orange,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF3A1E0A),
    onPrimaryContainer = Color(0xFFFFDBC8),
    secondary = Teal,
    onSecondary = Color.Black,
    secondaryContainer = Color(0xFF00382F),
    onSecondaryContainer = Color(0xFFB2F5E8),
    background = Color(0xFF101114),
    onBackground = Color(0xFFE8E8EC),
    surface = Color(0xFF101114),
    onSurface = Color(0xFFE8E8EC),
    surfaceVariant = Color(0xFF24262C),
    onSurfaceVariant = Color(0xFFB9BCC6),
    surfaceContainer = Color(0xFF1A1C21),
    surfaceContainerHigh = Color(0xFF22252B),
    surfaceContainerHighest = Color(0xFF2B2E35),
    outline = Color(0xFF3A3D45),
)

private val typography = Typography(
    headlineLarge = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.Black, letterSpacing = (-0.5).sp),
    titleLarge = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp),
    bodyMedium = TextStyle(fontSize = 14.sp),
    labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
)

@Composable
fun ClickShiftTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = typography, content = content)
}
