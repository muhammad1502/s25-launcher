package app.lawnchair.s25

import android.content.Context
import android.graphics.Color
import com.android.launcher3.Utilities

/** The colors that differ between light and dark. Both are the same design with its colors swapped. */
class S25Theme(
    val ink: Int,
    /** The weekday on the calendar icon. */
    val today: Int,
    val accent: Int,
    val good: Int,
    val destructive: Int,
    /** Over blurred wallpaper, on glass that holds icons and on glass that holds text. */
    val clearTint: Int,
    val regularTint: Int,
    /** Instead of glass when the phone does not blur: battery saver, reduced transparency. */
    val solid: Int,
    /** Under full pages such as the drawer, where [solid] would let Home shine through. */
    val sheet: Int,
    /** Of a text field, on any of the backgrounds above. */
    val field: Int,
    /** The chosen part of a switch, on [field]. */
    val chosen: Int,
    /** Behind the drawing on an icon that has no picture of its own to fill it, from top to bottom. */
    val plateTop: Int,
    val plateBottom: Int,
) {
    companion object {
        val Light = S25Theme(
            ink = 0xFF1D1D1F.toInt(), today = 0xFFE5342B.toInt(),
            accent = 0xFFFF9500.toInt(), good = 0xFF248A3D.toInt(), destructive = 0xFFAD001A.toInt(),
            clearTint = Color.argb(51, 255, 255, 255), regularTint = Color.argb(190, 255, 255, 255), solid = 0xE6F2F2F7.toInt(), sheet = 0xFFF2F2F7.toInt(), field = Color.argb(31, 118, 118, 128), chosen = Color.WHITE,
            plateTop = Color.WHITE, plateBottom = Color.WHITE,
        )
        val Dark = S25Theme(
            ink = Color.WHITE, today = 0xFFFF6961.toInt(),
            accent = 0xFFFFB340.toInt(), good = 0xFF6BE67A.toInt(), destructive = 0xFFFFB4AB.toInt(),
            clearTint = Color.argb(51, 0, 0, 0), regularTint = Color.argb(140, 0, 0, 0), solid = 0xE61C1C1E.toInt(), sheet = 0xFF1C1C1E.toInt(), field = Color.argb(61, 118, 118, 128), chosen = 0xFF636366.toInt(),
            plateTop = 0xFF313131.toInt(), plateBottom = 0xFF141414.toInt(),
        )

        fun of(dark: Boolean) = if (dark) Dark else Light
        fun of(context: Context) = of(Utilities.isDarkTheme(context))
    }
}

/** Every size, corner and color of the S25 look, except the drawings of the icons themselves, in Artwork.kt. */
object S25Style {
    /** Of an icon's width. Folders and icons share it. */
    const val ICON_CORNER = .225f

    /** Light on the edge of icons and glass, from the top left corner to the bottom right. */
    val Rim = intArrayOf(0x8CFFFFFF.toInt(), 0x0DFFFFFF, 0x0DFFFFFF, 0x4DFFFFFF)
    val RimStops = floatArrayOf(0f, .4f, .65f, 1f)

    /** Of an icon's width. */
    const val ICON_RIM = 1 / 48f

    /** The dot on an app with notifications. */
    const val BADGE = 0xFFFF3B30.toInt()

    // Everything below is in dp.

    /**
     * Everything larger than an icon: the dock, folders, menus, cards, sheets and widgets. It is the corner of Samsung's own
     * widgets, and in the dock it runs parallel to that of the icons. res/values/dimens.xml and ui/theme/Shape.kt repeat it.
     */
    const val PANEL_CORNER = 24f
    /** From the sides of the screen to the dock, and from the dock to its icons. */
    const val EDGE = 12f

    /** The buttons at the bottom while editing. */
    const val PILL = 32f
    const val PILL_WIDTH = 104f
    /** What a finger needs to hit something. */
    const val TOUCH = 48f
    /** The round button that removes a thing while editing, and how much around it answers to a finger. */
    const val REMOVE = 24f
    const val REMOVE_TOUCH = 40f
    const val REMOVE_FILL = 0xFFD8D8DC.toInt()
    const val REMOVE_INK = 0xFF2C2C2E.toInt()

    // The letters along the drawer: how high each is at most, how far from the edge, and how far in they answer to a finger.
    const val INDEX_STEP = 18f
    const val INDEX_INSET = 7f
    const val INDEX_TOUCH = 22f
    const val INDEX_TEXT = 10f

    /** The control panel on a wide screen. */
    const val PANEL_WIDTH = 400f
    /** Something that is switched on, in One UI's blue, and how far a slider is. Both are the same in light and dark. */
    const val ON = 0xFF0A7AFF.toInt()
    const val ON_INK = 0xFFFFFFFF.toInt()
    const val FILL = 0xF2FFFFFF.toInt()
    const val FILL_INK = 0xFF636366.toInt()

    /** Names of groups and buttons, in sp. */
    const val TITLE_TEXT = 13f
    const val BUTTON_TEXT = 15f

    // Glass: how far its rim reaches in, how far that bends the wallpaper, and its bright edge.
    const val GLASS_RIM = 12f
    const val GLASS_BEND = 24f
    const val GLASS_EDGE = 1f
    /** Of the wallpaper behind glass that holds icons, and behind glass that holds text. */
    const val CLEAR_BLUR = 4f
    const val REGULAR_BLUR = 28f
    /** Glass makes the colors behind it a little richer. */
    const val GLASS_VIBRANCY = 1.4f
}
