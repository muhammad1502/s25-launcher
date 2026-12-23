package app.lawnchair.s25

import android.app.UiModeManager
import android.app.WallpaperManager
import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import android.util.Log
import android.view.WindowManager
import androidx.core.graphics.drawable.toBitmap
import app.lawnchair.util.checkSamsungStock
import com.android.launcher3.Utilities
import com.android.launcher3.util.Executors.MAIN_EXECUTOR
import com.android.launcher3.util.Executors.UI_HELPER_EXECUTOR
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The wallpaper, blurred once and kept as two small pictures. Glass only has to draw the part of them that lies behind it,
 * which costs a frame next to nothing; blurring the live screen costs every frame.
 *
 * Android does not let an app read the wallpaper, so this works for one chosen here, with access to all files, or from a
 * screenshot ([S25GlassActivity]). For any other, [S25Glass] asks the system to blur what is behind the window.
 */
object S25Backdrop {
    /** [scale] turns a position on the screen into one in the picture. */
    class Layer(val shader: BitmapShader, val scale: Float)
    class Picture(val clear: Layer, val regular: Layer, val width: Int, val height: Int)

    var picture: Picture? = null
        private set
    /** Someone asked for plain surfaces: high contrast, or no transparency and blur. */
    var plain = false
        private set
    private val listeners = CopyOnWriteArrayList<Runnable>()
    private var loadedId = -1

    fun addListener(listener: Runnable) = listeners.add(listener)
    fun removeListener(listener: Runnable) = listeners.remove(listener)

    private fun file(context: Context) = File(context.filesDir, "wallpaper")
    private fun prefs(context: Context) = context.getSharedPreferences("s25", Context.MODE_PRIVATE)

    /** Call when Home appears: the wallpaper may have been changed elsewhere. */
    @JvmStatic
    fun refresh(context: Context) {
        val app = context.applicationContext
        val wantsPlain = Settings.Global.getInt(app.contentResolver, "disable_window_blurs", 0) == 1 ||
            Utilities.ATLEAST_U && app.getSystemService(UiModeManager::class.java).contrast >= HIGH_CONTRAST
        if (wantsPlain != plain) { plain = wantsPlain; listeners.forEach(Runnable::run) }
        UI_HELPER_EXECUTOR.execute {
            val manager = WallpaperManager.getInstance(app)
            val id = manager.getWallpaperId(WallpaperManager.FLAG_SYSTEM)
            if (id == loadedId && picture?.width == screen(app).first) return@execute
            loadedId = id
            val image = try {
                source(app, manager, id)
            } catch (e: Exception) {
                Log.w("S25Backdrop", "No picture of the wallpaper", e)
                null
            }
            show(image?.let { prepare(app, it) })
        }
    }

    private fun show(new: Picture?) = MAIN_EXECUTOR.execute {
        if (new == null && picture == null) return@execute
        picture = new
        listeners.forEach(Runnable::run)
    }

    private fun source(context: Context, manager: WallpaperManager, id: Int): Bitmap? {
        if (prefs(context).getInt(ID, -1) == id && file(context).exists()) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file(context))) { decoder, _, _ -> decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE }
        }
        if (manager.wallpaperInfo != null) return null // a live wallpaper has no picture
        return if (Environment.isExternalStorageManager()) manager.drawable?.toBitmap()?.copy(Bitmap.Config.ARGB_8888, false) else null
    }

    /** Sets the photo as the wallpaper and keeps a copy to make glass from. Slow. */
    fun choose(context: Context, photo: Uri, lock: Boolean) {
        val fitted = fitted(context, photo)
        val manager = WallpaperManager.getInstance(context)
        if (lock) manager.setBitmap(fitted, null, true, WallpaperManager.FLAG_LOCK)
        val temp = save(context, fitted)
        use(context, fitted, temp, manager.setBitmap(fitted, null, true, WallpaperManager.FLAG_SYSTEM))
    }

    /** Makes glass from this picture of the current wallpaper. Slow. */
    fun keep(context: Context, photo: Uri) {
        val fitted = fitted(context, photo)
        use(context, fitted, save(context, fitted), WallpaperManager.getInstance(context).getWallpaperId(WallpaperManager.FLAG_SYSTEM))
    }

    private fun save(context: Context, picture: Bitmap) = File(context.filesDir, "wallpaper.tmp").also { temp ->
        temp.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 95, it) }
    }

    private fun use(context: Context, picture: Bitmap, saved: File, id: Int) {
        check(saved.renameTo(file(context)))
        prefs(context).edit().putInt(ID, id).commit()
        loadedId = id
        show(prepare(context, picture))
    }

    private fun fitted(context: Context, photo: Uri): Bitmap {
        val (width, height) = screen(context)
        val decoded = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, photo)) { decoder, info, _ ->
            // Camera photos can be 200 megapixels: decode no larger than needed to cover the screen.
            val scale = max(width / info.size.width.toFloat(), height / info.size.height.toFloat())
            if (scale < 1) decoder.setTargetSize((info.size.width * scale).roundToInt().coerceAtLeast(1), (info.size.height * scale).roundToInt().coerceAtLeast(1))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        return cover(decoded, width, height)
    }

    private fun screen(context: Context) = context.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds.let { it.width() to it.height() }

    private fun prepare(context: Context, wallpaper: Bitmap): Picture {
        val (width, height) = screen(context)
        val density = context.resources.displayMetrics.density
        val magnified = if (WallpaperManager.getInstance(context).wallpaperInfo == null) magnified else 1f
        fun layer(shrink: Int, blur: Float): Layer {
            val small = cover(wallpaper, width / shrink, height / shrink, magnified)
            val pixels = IntArray(small.width * small.height).also { small.getPixels(it, 0, small.width, 0, 0, small.width, small.height) }
            softBlur(pixels, small.width, small.height, (blur * density / shrink).roundToInt().coerceAtLeast(1))
            val image = Bitmap.createBitmap(pixels, small.width, small.height, Bitmap.Config.ARGB_8888)
            val shader = BitmapShader(image.copy(Bitmap.Config.HARDWARE, false) ?: image, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR)
            shader.filterMode = BitmapShader.FILTER_MODE_LINEAR
            return Layer(shader, small.width / width.toFloat())
        }
        return Picture(layer(3, S25Style.CLEAR_BLUR), layer(8, S25Style.REGULAR_BLUR), width, height)
    }

    /** Android shows a photo a little larger than the screen, to have room for zooming out. One UI does not. */
    private val magnified by lazy {
        val id = Resources.getSystem().getIdentifier("config_wallpaperMaxScale", "dimen", "android")
        if (id == 0 || checkSamsungStock()) 1f else Resources.getSystem().getFloat(id)
    }

    /** How much larger than usual the system shows the window of Home at the moment. */
    var windowScale = 1f

    /** What the user can do to make the glass clear. */
    enum class Need { NOTHING, ACCESS, SCREENSHOT }

    fun need() = when {
        picture != null -> Need.NOTHING
        !Environment.isExternalStorageManager() -> Need.ACCESS
        else -> Need.SCREENSHOT
    }

    /** The middle of [image], filling [width] by [height]: where Android puts a wallpaper that does not scroll. */
    private fun cover(image: Bitmap, width: Int, height: Int, magnified: Float = 1f): Bitmap {
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val scale = magnified * max(width / image.width.toFloat(), height / image.height.toFloat())
        // Halving first keeps every pixel's weight, where one large step would skip most of them.
        var source = image
        while (scale * image.width / source.width < .5f) source = Bitmap.createScaledBitmap(source, source.width / 2, source.height / 2, true)
        val left = scale * image.width / source.width
        Canvas(result).run {
            translate((width - source.width * left) / 2, (height - source.height * left) / 2)
            scale(left, left)
            drawBitmap(source, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        return result
    }

    private const val ID = "wallpaper_id"
    private const val HIGH_CONTRAST = .75f
}

/** Three box blurs look the same as a Gaussian one with a standard deviation of [radius]. */
internal fun softBlur(pixels: IntArray, width: Int, height: Int, radius: Int) {
    val line = IntArray(max(width, height))
    fun pass(start: Int, step: Int, count: Int) {
        for (i in 0 until count) line[i] = pixels[start + i * step]
        var red = 0; var green = 0; var blue = 0
        fun add(i: Int, sign: Int) {
            val color = line[i.coerceIn(0, count - 1)]
            red += sign * (color shr 16 and 255); green += sign * (color shr 8 and 255); blue += sign * (color and 255)
        }
        for (i in -radius..radius) add(i, 1)
        val window = 2 * radius + 1
        for (i in 0 until count) {
            pixels[start + i * step] = (255 shl 24) or ((red + radius) / window shl 16) or ((green + radius) / window shl 8) or (blue + radius) / window
            add(i + radius + 1, 1)
            add(i - radius, -1)
        }
    }
    repeat(3) {
        for (y in 0 until height) pass(y * width, 1, width)
        for (x in 0 until width) pass(x, width, height)
    }
}
