package io.github.muhammad1502.launcher

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import com.kyant.shapes.RoundedCornerStyle
import com.kyant.shapes.RoundedRectangle
import kotlin.math.absoluteValue

/**
 * The colors that differ between light and dark. Both are the same design: glass is brightened under dark text or darkened
 * under white text, by the same amounts. ThemeTest holds them to WCAG contrast over the worst wallpaper.
 */
class Theme(
    val ink: Color,
    val destructive: Color,
    val accent: Color,
    val good: Color,
    /** What glass, and Home behind an open panel, is pushed towards: 1 is white, -1 is black. */
    val towards: Int,
    val clearTint: Color,
    val solid: Color,
    val sky: List<Color>,
    /** How strongly the colored lights shine in the built-in wallpaper. */
    val glow: Float,
    /** Behind the drawing on an icon that has no picture of its own to fill it. */
    val plate: List<Color>,
) {
    val pole = if (towards > 0) Color.White else Color.Black
    val quiet = ink.copy(alpha = .7f)
    val regularTint = pole.copy(alpha = .3f)
    val veil = pole.copy(alpha = .55f)

    companion object {
        val Light = Theme(
            ink = Color(0xFF1D1D1F), destructive = Color(0xFFAD001A), accent = Color(0xFFFF9500), good = Color(0xFF248A3D),
            towards = 1, clearTint = Color.White.copy(alpha = .2f), solid = Color(0xE6F2F2F7),
            sky = listOf(Color(0xFF14285E), Color(0xFF3B2C85), Color(0xFFB0467F), Color(0xFFF08A5D)), glow = 1f,
            plate = listOf(Color.White, Color.White),
        )
        val Dark = Theme(
            ink = Color.White, destructive = Color(0xFFFFB4AB), accent = Color(0xFFFFB340), good = Color(0xFF6BE67A),
            towards = -1, clearTint = Color.Black.copy(alpha = .2f), solid = Color(0xE61C1C1E),
            sky = listOf(Color(0xFF060B1C), Color(0xFF14102E), Color(0xFF3A1630), Color(0xFF5A2E22)), glow = .4f,
            plate = listOf(Color(0xFF313131), Color(0xFF141414)),
        )
    }
}

/**
 * Every size, corner, color and text style in the launcher, except the drawings of the icons themselves, in Artwork.kt.
 * Everything that moves is in [Motion].
 */
object Style {
    /** Follows the phone, but changes together with the icons, so the two never disagree. */
    var dark by mutableStateOf(false)
    val theme get() = if (dark) Theme.Dark else Theme.Light

    // Space between and inside things: steps of 4 dp.
    val Space1 = 4.dp
    val Space2 = 8.dp
    val Space3 = 12.dp
    val Space4 = 16.dp
    val Space5 = 20.dp
    val Space6 = 24.dp
    val Space8 = 32.dp
    /** From the sides of the screen to anything on it. */
    val Edge = Space4

    val Icon = 64.dp
    val SmallIcon = 24.dp
    /** Glass buttons on Home. Compose extends their touch area to 48 dp. */
    val Pill = 32.dp
    val PillWidth = 104.dp
    /** Menu rows, the search field and its button: Apple's 44 point minimum. */
    val Row = 44.dp
    val MenuWidth = 248.dp
    /** Nothing opens closer than this to the top or bottom of the screen. */
    val ScreenMargin = 48.dp
    val FolderTitle = 64.dp
    val WidgetPreview = 120.dp
    val Dots = 8.dp
    val Cross = 16.dp

    // The round remove button and the resize grip on the corners of things while editing.
    val Remove = 24.dp
    val RemoveTouch = 40.dp
    val Grip = 48.dp
    val GripArc = 40.dp
    val GripEnd = 34.dp
    val GripLine = 5.dp
    val GripRim = 8.dp

    val Line = 2.dp
    val Hairline = 1.dp
    val HourHand = 5.dp
    val MinuteHand = 3.5.dp
    val Ring = 96.dp
    val SmallRing = 76.dp
    val RingLine = 8.dp

    // Glass, for the thin kind. Panels multiply these, see [glass].
    val GlassBlur = 4.dp
    val GlassRim = 12.dp
    val GlassBend = 24.dp
    val GlassEdge = 1.dp
    val GlassEdgeBlur = .5.dp
    val GlassShadow = 16.dp
    /** Of Home behind an open panel. */
    val HomeBlur = 28.dp

    // One curve everywhere, Apple's continuous corner. The panel radius is the icon's plus the dock's padding.
    fun iconShape(size: Dp) = RoundedRectangle(size * .225f)
    // Glass and widgets are clipped live, and the GPU can only do that itself with circular corners. The CPU paints a mask for
    // any others, for every frame they are drawn in. The lens and the light on glass edges follow circular corners anyway.
    val PanelShape = RoundedRectangle(32.dp, RoundedCornerStyle.Circular)
    val PillShape = Capsule(RoundedCornerStyle.Circular)
    fun tileShape(size: Dp) = RoundedRectangle(size * .225f, RoundedCornerStyle.Circular)

    /** Text on glass and on the veil. */
    val Ink get() = theme.ink
    val Quiet get() = theme.quiet
    val Destructive get() = theme.destructive
    val Accent get() = theme.accent
    val Good get() = theme.good
    /** Over glass with text on it: keeps the text above 4.5:1 whatever the wallpaper. */
    val RegularTint get() = theme.regularTint
    /** Over glass that only holds icons. */
    val ClearTint get() = theme.clearTint
    /** Replaces glass in battery saver and high contrast. */
    val Solid get() = theme.solid
    /** Over Home behind an open panel. */
    val Veil get() = theme.veil

    // The same in both themes.
    /** Text on the wallpaper itself, dark or bright. */
    val OnDark = Color.White
    val OnBright = Color(0xFF1D1D1F)
    val Badge = Color(0xFFD8D8DC)
    val BadgeInk = Color(0xFF2C2C2E)
    val Shade = Color.Black
    val Pressed = Color.Black.copy(alpha = .35f)
    val Glow = Color.White.copy(alpha = .28f)
    /** The bright edge iOS 26 puts on icons: light from the top left, a fainter return at the bottom right. */
    val IconRim = listOf(Color(0x8CFFFFFF), Color(0x0DFFFFFF), Color(0x0DFFFFFF), Color(0x4DFFFFFF))
    /** The lights in the built-in wallpaper. */
    val Lights = listOf(Color(0xCC2F9BFF), Color(0xB3FF5FA8), Color(0xA6FFC46B), Color(0x9954E0D0))

    // Sizes and weights of the iOS text styles Title 1, Body, Subhead and Caption 1.
    val Title get() = TextStyle(color = Ink, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    val Body get() = TextStyle(color = Ink, fontSize = 17.sp)
    val Button get() = TextStyle(color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    /** The time. */
    val Clock get() = TextStyle(color = Ink, fontSize = 56.sp, fontWeight = FontWeight.Light, lineHeight = 60.sp)
    /** Caption 2, the smallest text iOS allows. */
    val Small get() = TextStyle(color = Ink, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    val Label = TextStyle(
        color = OnDark, fontSize = 12.sp, lineHeight = 16.sp, textAlign = TextAlign.Center,
        shadow = Shadow(Color.Black.copy(alpha = .45f), Offset(0f, 1f), 5f),
    )
}

/** The color of text that is not on glass: by the wallpaper on Home, by the theme over the veil. */
val LocalInk = compositionLocalOf { Style.OnDark }

/** This style in [ink]. The shadow is only for white text. */
fun TextStyle.on(ink: Color) = copy(color = ink, shadow = shadow.takeIf { ink == Style.OnDark })

/** Page dots, squeezed together when there are too many for the space. */
fun DrawScope.pageDots(count: Int, position: Float, ink: Color) {
    val step = minOf(Style.Space3.toPx(), size.width / count)
    repeat(count) { i ->
        val near = (1 - (i - position).absoluteValue).coerceIn(0f, 1f)
        drawCircle(ink.copy(alpha = .4f + .6f * near), step * .27f, Offset(center.x + (i - (count - 1) / 2f) * step, center.y))
    }
}
