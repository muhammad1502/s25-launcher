package io.github.muhammad1502.launcher

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeTest {
    private val themes = mapOf("light" to Theme.Light, "dark" to Theme.Dark)
    private val wallpapers = listOf(Color.Black, Color.White)

    /** What [Modifier.glass] makes of a plain [behind], tint included. */
    private fun glass(theme: Theme, behind: Color): Color {
        val c = ((behind.red - .5f) * .65f + .5f + theme.towards * .175f).coerceIn(0f, 1f)
        return theme.regularTint.compositeOver(Color(c, c, c))
    }

    private fun check(what: String, atLeast: Double, ink: Color, on: Color) {
        val a = ink.compositeOver(on).luminance() + .05
        val b = on.luminance() + .05
        val contrast = maxOf(a, b) / minOf(a, b)
        assertTrue("$what: $contrast", contrast >= atLeast)
    }

    @Test fun `text is readable in both themes on the worst wallpaper`() = themes.forEach { (name, theme) ->
        for (wallpaper in wallpapers) {
            check("$name, on glass on Home", 4.5, theme.ink, glass(theme, wallpaper))
            val veiled = theme.veil.compositeOver(wallpaper)
            check("$name, on the veil", 4.5, theme.ink, veiled)
            check("$name, in a panel", 4.5, theme.ink, glass(theme, veiled))
            check("$name, quiet text in a panel", 4.5, theme.quiet, glass(theme, veiled))
            check("$name, remove", 4.5, theme.destructive, glass(theme, veiled))
            check("$name, without glass", 4.5, theme.ink, theme.solid.compositeOver(wallpaper))
        }
        check("$name, today's date", 4.5, Style.OnBright, theme.accent)
    }

    private val size = 20
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()
    private val green = 0xFF25D366.toInt()

    /** A square of [drawing] around a square of [middle], on [ground]. */
    private fun icon(ground: Int, drawing: Int, middle: Int = drawing) = IntArray(size * size) {
        val out = maxOf(kotlin.math.abs(it % size - 10), kotlin.math.abs(it / size - 10))
        if (out > 6) ground else if (out > 2) drawing else middle
    }

    private fun dark(ground: Int, drawing: Int, middle: Int = drawing) = darkDrawing(icon(ground, drawing, middle), null, size)!!
        .also { assertEquals("the plate shows", 0, it[0] ushr 24) }
        .let { it[10 * size + 5] to it[10 * size + 10] }

    @Test fun `every kind of icon goes dark, and pictures are left alone`() {
        assertEquals("a colored drawing keeps its color, white inside included", green to white, dark(white, green, white))
        assertEquals("a black one turns white and its holes show the plate", white to 0, dark(white, black, white).let { it.first to (it.second ushr 24) })
        assertEquals("a white one takes the color", green, dark(green, white).first)
        assertEquals("so does a black one", green, dark(green, black).first)
        assertEquals("on black nothing changes", green, dark(black, green).first)
        val noise = java.util.Random(1)
        assertEquals("a picture", null, darkDrawing(IntArray(size * size) { noise.nextInt() or black }, null, size))
        assertEquals("nothing drawn", null, darkDrawing(IntArray(size * size) { white }, null, size))
    }
}
