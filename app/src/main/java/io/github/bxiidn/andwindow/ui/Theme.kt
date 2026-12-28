package io.github.bxiidn.andwindow.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bxiidn.andwindow.R

/** A room at night, lit by whatever is outside the window. One palette, used in both system themes. */
object Room {
    val Wall = Color(0xFF0C2D33)
    val WallDeep = Color(0xFF08232A)
    val Panel = Color(0xFF133C44)
    val PanelHigh = Color(0xFF1B4B54)
    val Line = Color(0xFF2A5F68)
    val Cream = Color(0xFFFBF1DD)
    val Mist = Color(0xFFA9C4C0)
    val Coral = Color(0xFFFF7350)
    val CoralInk = Color(0xFF330F04)
    val Sun = Color(0xFFFFC65C)
    val Sky = Color(0xFF7FD1E8)
    val Leaf = Color(0xFF6FBF8B)
}

@OptIn(ExperimentalTextApi::class)
private fun variable(res: Int, weight: Int) =
    Font(res, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

val Display = FontFamily(variable(R.font.unbounded, 500), variable(R.font.unbounded, 700))
val Body = FontFamily(variable(R.font.figtree, 400), variable(R.font.figtree, 500), variable(R.font.figtree, 600), variable(R.font.figtree, 700))

private val type = Typography(
    displaySmall = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 38.sp, letterSpacing = (-0.8).sp),
    headlineSmall = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontFamily = Display, fontWeight = FontWeight.Medium, fontSize = 18.sp, lineHeight = 24.sp, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontFamily = Body, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = Body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = Body, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontFamily = Body, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontFamily = Body, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = Body, fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 22.sp),
    labelMedium = TextStyle(fontFamily = Body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 18.sp),
)

@Composable
fun AndWindowTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = Room.Coral, onPrimary = Room.CoralInk, primaryContainer = Room.PanelHigh, onPrimaryContainer = Room.Cream,
        secondary = Room.Sun, onSecondary = Room.CoralInk, secondaryContainer = Room.Sun, onSecondaryContainer = Room.CoralInk,
        background = Room.Wall, onBackground = Room.Cream, surface = Room.Wall, onSurface = Room.Cream,
        surfaceVariant = Room.Panel, onSurfaceVariant = Room.Mist, outline = Room.Line, outlineVariant = Room.Line,
        surfaceContainer = Room.Panel, surfaceContainerLow = Room.Panel, surfaceContainerHigh = Room.Panel, surfaceContainerHighest = Room.PanelHigh,
        error = Color(0xFFFFA08A), onError = Room.CoralInk,
    ),
    typography = type,
    shapes = Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(20.dp), large = RoundedCornerShape(28.dp)),
    content = content,
)
