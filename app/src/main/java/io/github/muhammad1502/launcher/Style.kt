package io.github.muhammad1502.launcher

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import kotlin.math.absoluteValue

/** Every size, corner, color and text style in the launcher. Lengths are multiples of 4 dp. Springs are in [Motion]. */
object Style {
    val Icon = 64.dp
    /** From the sides of the screen to anything on it. */
    val Edge = 16.dp
    /** Glass buttons on Home. Compose extends their touch area to 48 dp. */
    val Pill = 32.dp
    val PillWidth = 104.dp
    /** Menu rows, the search field and its button: Apple's 44 point minimum. */
    val Row = 44.dp

    // One curve everywhere, Apple's continuous corner. The panel radius is the icon's plus the dock's padding.
    fun iconShape(size: Dp) = RoundedRectangle(size * .225f)
    val PanelShape = RoundedRectangle(32.dp)
    val PillShape = Capsule()

    val Ink = Color.White
    val Quiet = Color.White.copy(alpha = .7f)
    val DarkInk = Color(0xFF1D1D1F)
    val Destructive = Color(0xFFFFB4AB)
    val Accent = Color(0xFFFFB340)
    val Good = Color(0xFF6BE67A)
    val Badge = Color(0xFFD8D8DC)
    val BadgeInk = Color(0xFF2C2C2E)
    /** Over glass with text on it: keeps white text above 4.5:1 even on a white wallpaper. */
    val RegularTint = Color.Black.copy(alpha = .3f)
    /** Over glass that only holds icons. */
    val ClearTint = Color.White.copy(alpha = .1f)
    /** Replaces glass in battery saver and high contrast. */
    val Solid = Color(0xE61C1C1E)

    // Sizes and weights of the iOS text styles Title 1, Body, Subhead and Caption 1.
    val Title = TextStyle(color = Ink, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    val Body = TextStyle(color = Ink, fontSize = 17.sp)
    val Button = TextStyle(color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    /** The time. */
    val Clock = TextStyle(color = Ink, fontSize = 56.sp, fontWeight = FontWeight.Light, lineHeight = 60.sp)
    /** Caption 2, the smallest text iOS allows. */
    val Small = TextStyle(color = Ink, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    val Label = TextStyle(
        color = Ink, fontSize = 12.sp, lineHeight = 16.sp, textAlign = TextAlign.Center,
        shadow = Shadow(Color.Black.copy(alpha = .45f), Offset(0f, 1f), 5f),
    )
}

/** The color of text that sits on the wallpaper itself: dark when the wallpaper is bright. */
val LocalInk = compositionLocalOf { Style.Ink }

/** This style in [ink]. The shadow is only for white text. */
fun TextStyle.on(ink: Color) = if (ink == Style.Ink) this else copy(color = ink, shadow = null)

/** Page dots, squeezed together when there are too many for the space. */
fun DrawScope.pageDots(count: Int, position: Float, ink: Color = Style.Ink) {
    val step = minOf(12.dp.toPx(), size.width / count)
    repeat(count) { i ->
        val near = (1 - (i - position).absoluteValue).coerceIn(0f, 1f)
        drawCircle(ink.copy(alpha = .4f + .6f * near), step * .27f, Offset(center.x + (i - (count - 1) / 2f) * step, center.y))
    }
}
