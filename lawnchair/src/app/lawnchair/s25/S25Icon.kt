package app.lawnchair.s25

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.lawnchair.preferences.PreferenceManager
import com.android.launcher3.Utilities
import com.android.launcher3.graphics.ShapeDelegate
import com.android.launcher3.icons.IconNormalizer.ICON_VISIBLE_AREA_FACTOR
import com.kyant.shapes.RoundedRectangle

/** The look of every icon, in one place: Home, the drawer, folders, menus and search all show the very same picture. */
object S25Icon {
    /** Raise this when icons are drawn differently, or phones keep showing the ones they stored. */
    private const val VERSION = 3

    /** Icon packs and Android's single-color icons bring their own look. */
    @JvmStatic
    fun isOn(context: Context) = PreferenceManager.getInstance(context).run {
        s25Icons.get() && !themedIcons.get() && !drawerThemedIcons.get() && iconPackPackage.get().isEmpty()
    }

    /** Changes whenever stored icons no longer match. */
    fun state(context: Context) = if (isOn(context)) "$VERSION${if (Utilities.isDarkTheme(context)) "d" else "l"}" else "off"

    /** [icon] with its final shape, edge and theme, inside the margin Launcher3 keeps around icons for badges. Slow. */
    @JvmStatic
    fun draw(context: Context, icon: Drawable, size: Int, shape: ShapeDelegate): Bitmap {
        val dark = Utilities.isDarkTheme(context)
        val visible = (size * ICON_VISIBLE_AREA_FACTOR).toInt()
        val path = if (shape is ShapeDelegate.RoundedSquare && shape.radiusRatio == 2 * S25Style.ICON_CORNER) s25IconPath(visible) else shape.getPath(visible.toFloat())
        val shaped = shaped(visible, path) { canvas ->
            if (icon is S25Artwork) drawArtwork(context, icon.packageName, canvas, visible, dark) else drawAppIcon(icon, canvas, visible, dark)
        }
        val whole = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val inset = (size - visible) / 2f
        Canvas(whole).drawBitmap(shaped, inset, inset, null)
        return whole
    }
}

/** Our own icon for an app. It can draw itself, for the few places that show an app's icon without the icon factory. */
class S25Artwork(private val context: Context, val packageName: String) : Drawable() {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        val size = bounds.width()
        val icon = shaped(size, s25IconPath(size)) { drawArtwork(context, packageName, it, size, Utilities.isDarkTheme(context)) }
        canvas.drawBitmap(icon, null, bounds, paint)
    }

    override fun getIntrinsicWidth() = (72 * context.resources.displayMetrics.density).toInt()
    override fun getIntrinsicHeight() = intrinsicWidth
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
    override fun getConstantState() = object : ConstantState() {
        override fun newDrawable() = S25Artwork(context, packageName)
        override fun getChangingConfigurations() = 0
    }
}

fun s25IconPath(size: Int) = s25Path(size.toFloat(), size.toFloat(), size * S25Style.ICON_CORNER)

/** Apple's continuous corner, which everything has. All in pixels. */
fun s25Path(width: Float, height: Float, corner: Float): Path {
    val fits = minOf(corner, width / 2, height / 2)
    return when (val outline = RoundedRectangle(fits.dp).createOutline(Size(width, height), LayoutDirection.Ltr, Density(1f))) {
        is Outline.Generic -> outline.path.asAndroidPath()
        else -> Path().apply { addRoundRect(0f, 0f, width, height, fits, fits, Path.Direction.CW) }
    }
}

/** A plain card. */
class S25Card(color: Int, private val corner: Float) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).also { it.color = color }
    private var path = Path()

    override fun onBoundsChange(bounds: Rect) {
        path = s25Path(bounds.width().toFloat(), bounds.height().toFloat(), corner).apply { offset(bounds.left.toFloat(), bounds.top.toFloat()) }
    }

    override fun draw(canvas: Canvas) = canvas.drawPath(path, paint)
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

private fun drawAppIcon(icon: Drawable, canvas: Canvas, size: Int, dark: Boolean) {
    val flat = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    var back: Bitmap? = null
    if (icon is AdaptiveIconDrawable) {
        val bleed = (size * AdaptiveIconDrawable.getExtraInsetFraction()).toInt()
        fun Drawable.on(bitmap: Bitmap) = Canvas(bitmap).let { setBounds(-bleed, -bleed, size + bleed, size + bleed); draw(it) }
        drawPlate(Canvas(flat), size, false) // some apps leave the background out
        icon.background?.on(flat)
        if (dark) back = flat.copy(Bitmap.Config.ARGB_8888, false)
        icon.foreground?.on(flat)
    } else drawOldIcon(icon, Canvas(flat), size)

    fun Bitmap.pixels() = IntArray(size * size).also { getPixels(it, 0, size, 0, 0, size, size) }
    val drawing = if (dark) darkDrawing(flat.pixels(), back?.pixels(), size) else null
    if (drawing == null) return canvas.drawBitmap(flat, 0f, 0f, null)
    drawPlate(canvas, size, true)
    canvas.drawBitmap(Bitmap.createBitmap(drawing, size, size, Bitmap.Config.ARGB_8888), 0f, 0f, null)
}

private fun shaped(size: Int, shape: Path, drawArt: (Canvas) -> Unit): Bitmap {
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val art = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    drawArt(Canvas(art))
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.shader = BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    canvas.drawPath(shape, paint)
    paint.shader = LinearGradient(
        0f, 0f, size.toFloat(), size.toFloat(),
        S25Style.Rim, S25Style.RimStops, Shader.TileMode.CLAMP,
    )
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = size * S25Style.ICON_RIM
    canvas.clipPath(shape)
    canvas.drawPath(shape, paint)
    return bitmap
}
