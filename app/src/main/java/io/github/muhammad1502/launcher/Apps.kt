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
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

class App(val key: String, val label: String, val info: LauncherActivityInfo, val icon: ImageBitmap)

/** Every launchable app in every profile (work profile included), sorted by name. Slow: call off the main thread. */
fun loadApps(context: Context, iconPx: Int): List<App> {
    val launcherApps = context.getSystemService(LauncherApps::class.java)
    val users = context.getSystemService(UserManager::class.java)
    return launcherApps.profiles
        .flatMap { launcherApps.getActivityList(null, it) }
        .filter { it.componentName.packageName != context.packageName }
        .map { info ->
            val key = "${info.componentName.flattenToString()}#${users.getSerialNumberForUser(info.user)}"
            val icon = BitmapDrawable(context.resources, squircleIcon(info.getIcon(0), iconPx))
            val badged = context.packageManager.getUserBadgedIcon(icon, info.user) // unchanged for the main profile
            App(key, info.label.toString(), info, draw(badged, iconPx).asImageBitmap())
        }
        .sortedBy { it.label.lowercase() }
}

fun categoryName(context: Context, app: App?): String =
    app?.info?.applicationInfo?.let { ApplicationInfo.getCategoryTitle(context, it.category) }?.toString() ?: "Folder"

private fun draw(drawable: Drawable, size: Int): Bitmap {
    (drawable as? BitmapDrawable)?.bitmap?.let { return it }
    return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also {
        drawable.setBounds(0, 0, size, size)
        drawable.draw(Canvas(it))
    }
}

/** Superellipse with exponent 5, close to the continuous-corner shape iOS masks icons with. */
fun squircle(size: Float) = Path().apply {
    val r = size / 2
    for (i in 0 until 120) {
        val t = 2 * PI * i / 120
        val x = r + r * sign(cos(t)) * abs(cos(t)).pow(2 / 5.0)
        val y = r + r * sign(sin(t)) * abs(sin(t)).pow(2 / 5.0)
        if (i == 0) moveTo(x.toFloat(), y.toFloat()) else lineTo(x.toFloat(), y.toFloat())
    }
    close()
}

private fun squircleIcon(icon: Drawable, size: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val shape = squircle(size.toFloat())
    val art = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    Canvas(art).run {
        if (icon is AdaptiveIconDrawable) {
            val bleed = (size * AdaptiveIconDrawable.getExtraInsetFraction()).toInt()
            listOfNotNull(icon.background, icon.foreground).forEach {
                it.setBounds(-bleed, -bleed, size + bleed, size + bleed)
                it.draw(this)
            }
        } else {
            drawColor(Color.WHITE)
            val inset = size / 8
            icon.setBounds(inset, inset, size - inset, size - inset)
            icon.draw(this)
        }
    }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.shader = BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    canvas.drawPath(shape, paint)
    // The bright edge iOS 26 puts on icons: light from the top left, a fainter return at the bottom right.
    paint.shader = LinearGradient(
        0f, 0f, size.toFloat(), size.toFloat(),
        intArrayOf(0x8CFFFFFF.toInt(), 0x0DFFFFFF, 0x0DFFFFFF, 0x4DFFFFFF), floatArrayOf(0f, .4f, .65f, 1f), Shader.TileMode.CLAMP,
    )
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = size / 48f
    canvas.clipPath(shape)
    canvas.drawPath(shape, paint)
    return bitmap
}

private fun wallpaperFile(context: Context) = File(context.filesDir, "wallpaper")

fun loadWallpaper(context: Context): ImageBitmap? =
    wallpaperFile(context).takeIf { it.exists() }?.let { runCatching { decode(context, ImageDecoder.createSource(it)) }.getOrNull() }

/** Copies the picked photo, so it survives the original being deleted. */
fun saveWallpaper(context: Context, uri: Uri): ImageBitmap {
    val image = decode(context, ImageDecoder.createSource(context.contentResolver, uri))
    val temp = File(context.filesDir, "wallpaper.tmp")
    temp.outputStream().use { image.asAndroidBitmap().compress(Bitmap.CompressFormat.JPEG, 95, it) }
    check(temp.renameTo(wallpaperFile(context)))
    return image
}

/** Decodes no larger than needed to cover the screen: camera photos can be 200 megapixels. */
private fun decode(context: Context, source: ImageDecoder.Source): ImageBitmap =
    ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        val screen = context.resources.displayMetrics
        val scale = max(screen.widthPixels / info.size.width.toFloat(), screen.heightPixels / info.size.height.toFloat())
        if (scale < 1) decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }.asImageBitmap()
