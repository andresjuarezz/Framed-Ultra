package com.andres.framedultra.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object FramedColors {
    val ObsidianBg = Color(0xFF0A0A0B)
    val SmokedGlass = Color(0xCC141416)
    val GlassBorder = Color(0x26FFFFFF)
    val LeicaAmber = Color(0xFFD4AF37)
    val LockEmerald = Color(0xFF10B981)
    val BoneWhite = Color(0xFFF5F5F4)
    val MutedSilver = Color(0xFF9CA3AF)
    val DangerRed = Color(0xFFEF4444)
    val GalleryWhite = Color(0xFFFAF9F6)
    val ObsidianFolio = Color(0xFF0D0D0F)
}

object FramedTypography {
    val TabularTelemetry = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontFeatureSettings = "tnum",
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        color = FramedColors.BoneWhite,
        letterSpacing = 0.4.sp
    )

    val TabularMicro = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontFeatureSettings = "tnum",
        fontSize = 10.sp,
        fontWeight = FontWeight.Normal,
        color = FramedColors.MutedSilver,
        letterSpacing = 0.3.sp
    )

    val InstrumentLabel = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        color = FramedColors.BoneWhite,
        letterSpacing = 0.6.sp
    )

    val SectionHeader = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        color = FramedColors.MutedSilver,
        letterSpacing = 1.6.sp
    )
}

private val FramedDarkScheme = darkColorScheme(
    primary = FramedColors.LeicaAmber,
    onPrimary = FramedColors.ObsidianBg,
    secondary = FramedColors.LockEmerald,
    onSecondary = FramedColors.ObsidianBg,
    background = FramedColors.ObsidianBg,
    onBackground = FramedColors.BoneWhite,
    surface = FramedColors.SmokedGlass,
    onSurface = FramedColors.BoneWhite,
    surfaceVariant = Color(0xFF1A1B1F),
    onSurfaceVariant = FramedColors.MutedSilver,
    outline = FramedColors.GlassBorder,
    error = FramedColors.DangerRed
)

@Composable
fun FramedUltraTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = FramedDarkScheme,
        content = content
    )
}

@Composable
fun SmokedGlassPill(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(999.dp),
    borderColor: Color = FramedColors.GlassBorder,
    backgroundColor: Color = FramedColors.SmokedGlass,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier,
        shape = shape,
        color = backgroundColor,
        border = BorderStroke(1.dp, borderColor),
        content = content
    )
}
