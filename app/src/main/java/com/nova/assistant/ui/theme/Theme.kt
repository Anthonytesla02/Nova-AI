package com.nova.assistant.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val NovaObsidian = Color(0xFF070A10)
val NovaSurface = Color(0xFF0E1420)
val NovaSurfaceElevated = Color(0xFF161F30)
val NovaSurfaceBorder = Color(0xFF24324A)
val NovaCyan = Color(0xFF38BDF8)
val NovaIndigo = Color(0xFF818CF8)
val NovaEmerald = Color(0xFF34D399)
val NovaAmber = Color(0xFFFBBF24)
val NovaCoral = Color(0xFFF87171)
val NovaTextPrimary = Color(0xFFF1F5F9)
val NovaTextSecondary = Color(0xFF94A3B8)

private val NovaDarkColorScheme = darkColorScheme(
    primary = NovaCyan,
    onPrimary = Color(0xFF04101A),
    secondary = NovaIndigo,
    onSecondary = Color(0xFF090D1A),
    tertiary = NovaEmerald,
    background = NovaObsidian,
    onBackground = NovaTextPrimary,
    surface = NovaSurface,
    onSurface = NovaTextPrimary,
    surfaceVariant = NovaSurfaceElevated,
    onSurfaceVariant = NovaTextSecondary,
    outline = NovaSurfaceBorder,
    error = NovaCoral,
    onError = Color(0xFF1A0505)
)

private val NovaTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.5.sp,
        lineHeight = 21.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    )
)

@Composable
fun NovaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NovaDarkColorScheme,
        typography = NovaTypography,
        content = content
    )
}
