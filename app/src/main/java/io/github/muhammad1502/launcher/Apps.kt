package io.github.muhammad1502.launcher

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.UserManager
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import android.app.WallpaperManager
import android.content.pm.ShortcutInfo
import java.io.File
import kotlin.math.max

class App(val key: String, val label: String, val info: LauncherActivityInfo, val icon: ImageBitmap)

/**
 * Every launchable app in every profile (work profile included), sorted by name. Slow: call off the main thread.
 * Apps in [keep] are reused as they are. What [pack] draws is shown as it is, and the others get the usual icons.
 */
suspend fun loadApps(context: Context, iconPx: Int, ownIcons: Boolean, dark: Boolean, pack: IconPack?, keep: Map<String, App>): List<App> = coroutineScope {
    val launcherApps = context.getSystemService(LauncherApps::class.java)
    val users = context.getSystemService(UserManager::class.java)
    launcherApps.profiles
        .flatMap { launcherApps.getActivityList(null, it) }
        .filter { it.componentName.packageName != context.packageName }
        .map { info ->
            async {
                val key = "${info.componentName.flattenToString()}#${users.getSerialNumberForUser(info.user)}"
                keep[key]?.let { return@async it }
                val icon = pack?.icon(info.componentName.flattenToString())?.let { BitmapDrawable(context.resources, scaled(it, iconPx)) } ?: BitmapDrawable(context.resources, maskedIcon(iconPx) { canvas ->
                    if (!ownIcons || !drawArtwork(context, info.componentName.packageName, canvas, iconPx, dark)) drawAppIcon(info.getIcon(0), canvas, iconPx, dark && ownIcons)
                })
                val badged = context.packageManager.getUserBadgedIcon(icon, info.user) // unchanged for the main profile
                App(key, info.label.toString(), info, draw(badged, iconPx).onGpu().asImageBitmap())
            }
        }
        .awaitAll()
        .sortedBy { it.label.lowercase() }
}

fun categoryName(context: Context, app: App?): String =
    app?.info?.applicationInfo?.let { ApplicationInfo.getCategoryTitle(context, it.category) }?.toString() ?: "Folder"

/** Uploads now, off the main thread, instead of during the first frame that shows it. */
private fun Bitmap.onGpu() = copy(Bitmap.Config.HARDWARE, false) ?: this

private fun scaled(drawable: Drawable, size: Int) = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also {
    drawable.setBounds(0, 0, size, size)
    (drawable as? BitmapDrawable)?.setFilterBitmap(true)
    drawable.draw(Canvas(it))
}

private fun draw(drawable: Drawable, size: Int): Bitmap {
    (drawable as? BitmapDrawable)?.bitmap?.let { return it }
    return scaled(drawable, size)
}

private fun iconPath(size: Int): Path =
    when (val outline = Style.iconShape(size.dp).createOutline(Size(size.toFloat(), size.toFloat()), LayoutDirection.Ltr, Density(1f))) {
        is Outline.Generic -> outline.path.asAndroidPath()
        else -> Path().apply { addRoundRect(0f, 0f, size.toFloat(), size.toFloat(), size * .225f, size * .225f, Path.Direction.CW) }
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

private fun maskedIcon(size: Int, drawArt: (Canvas) -> Unit): Bitmap {
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val shape = iconPath(size)
    val art = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    drawArt(Canvas(art))
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.shader = BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    canvas.drawPath(shape, paint)
    paint.shader = LinearGradient(
        0f, 0f, size.toFloat(), size.toFloat(),
        Style.IconRim.map { it.toArgb() }.toIntArray(), floatArrayOf(0f, .4f, .65f, 1f), Shader.TileMode.CLAMP,
    )
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = size / 48f
    canvas.clipPath(shape)
    canvas.drawPath(shape, paint)
    return bitmap
}

/** Something an app offers directly, such as "New message". */
class Shortcut(val info: ShortcutInfo, val label: String, val icon: ImageBitmap?)

/** Slow. Empty until this is the default home app: Android shows shortcuts to no other. */
fun loadShortcuts(context: Context, app: App): List<Shortcut> = runCatching {
    val launcherApps = context.getSystemService(LauncherApps::class.java)
    if (!launcherApps.hasShortcutHostPermission()) return emptyList()
    val query = LauncherApps.ShortcutQuery().setActivity(app.info.componentName)
        .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST)
    launcherApps.getShortcuts(query, app.info.user).orEmpty()
        .sortedWith(compareBy({ !it.isDeclaredInManifest }, { it.rank })).take(4)
        .map {
            val icon = launcherApps.getShortcutIconDrawable(it, context.resources.displayMetrics.densityDpi)
            Shortcut(it, it.shortLabel.toString(), icon?.let { drawable -> draw(drawable, 96).asImageBitmap() })
        }
}.getOrDefault(emptyList())

/** [bright] when dark text reads better on it than white. */
class Picture(val image: ImageBitmap, val bright: Boolean)

private fun isBright(image: ImageBitmap): Boolean {
    val small = image.asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false).let { Bitmap.createScaledBitmap(it, 16, 16, true) }
    val pixels = IntArray(256).also { small.getPixels(it, 0, 16, 0, 0, 16, 16) }
    return pixels.map { Color.luminance(it) }.average() > .45
}

private fun wallpaperFile(context: Context) = File(context.filesDir, "wallpaper")

fun loadWallpaper(context: Context): Picture? =
    wallpaperFile(context).takeIf { it.exists() }?.let { runCatching { decode(context, ImageDecoder.createSource(it), ImageDecoder.ALLOCATOR_HARDWARE).let { image -> Picture(image, isBright(image)) } }.getOrNull() }

/** Copies the picked photo, so it survives the original being deleted. */
fun saveWallpaper(context: Context, uri: Uri): Picture {
    val image = decode(context, ImageDecoder.createSource(context.contentResolver, uri), ImageDecoder.ALLOCATOR_SOFTWARE)
    val temp = File(context.filesDir, "wallpaper.tmp")
    temp.outputStream().use { image.asAndroidBitmap().compress(Bitmap.CompressFormat.JPEG, 95, it) }
    check(temp.renameTo(wallpaperFile(context)))
    return checkNotNull(loadWallpaper(context))
}

/** The lock screen itself belongs to the phone; its picture is the part an app may set. The clock and widgets stay. */
fun setLockWallpaper(context: Context, uri: Uri) {
    context.contentResolver.openInputStream(uri).use {
        WallpaperManager.getInstance(context).setStream(checkNotNull(it), null, true, WallpaperManager.FLAG_LOCK)
    }
}

/** Decodes no larger than needed to cover the screen: camera photos can be 200 megapixels. */
private fun decode(context: Context, source: ImageDecoder.Source, allocator: Int): ImageBitmap =
    ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        val screen = context.resources.displayMetrics
        val scale = max(screen.widthPixels / info.size.width.toFloat(), screen.heightPixels / info.size.height.toFloat())
        if (scale < 1) decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
        decoder.allocator = allocator
    }.asImageBitmap()
