package app.lawnchair.s25

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import com.android.launcher3.R
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** [night] colors the glyph in the dark theme, where the color moves from the plate to the drawing, as in iOS. */
private class Art(val glyph: Int, val top: Int, val bottom: Int, val night: Int)

private fun art(glyph: Int, top: Long, bottom: Long, night: Long = top) =
    Art(glyph, (0xFF000000 or top).toInt(), (0xFF000000 or bottom).toInt(), (0xFF000000 or night).toInt())

/**
 * Matching icons for the phone's own apps. Apps with a brand of their own, such as WhatsApp or YouTube, keep their icon.
 * Glyphs are Google's Material Symbols.
 */
private val ARTWORK: Map<String, Art> = buildMap {
    fun put(art: Art, vararg packages: String) = packages.forEach { put(it, art) }
    put(art(R.drawable.glyph_call, 0x62E06C, 0x23B33A), "com.samsung.android.dialer", "com.google.android.dialer", "com.android.dialer")
    put(art(R.drawable.glyph_chat_bubble, 0x5AB6FF, 0x1673F0), "com.samsung.android.messaging", "com.google.android.apps.messaging", "com.android.messaging")
    put(art(R.drawable.glyph_photo_camera, 0x5A5A60, 0x242428, 0xE5E5EA), "com.sec.android.app.camera", "com.android.camera2")
    put(art(R.drawable.glyph_settings, 0xA3A3AA, 0x62626A, 0xC7C7CC), "com.android.settings")
    put(art(R.drawable.glyph_photo_library, 0xFF8FAE, 0xEE3A70), "com.sec.android.gallery3d", "com.android.gallery3d")
    put(art(R.drawable.glyph_schedule, 0x3A3A3E, 0x0E0E10, 0xE5E5EA), "com.sec.android.app.clockpackage", "com.google.android.deskclock", "com.android.deskclock")
    put(art(R.drawable.glyph_calculate, 0xFFB340, 0xF58A00), "com.sec.android.app.popupcalculator", "com.google.android.calculator", "com.android.calculator2")
    put(art(R.drawable.glyph_mail, 0x9A97FF, 0x5B54E8), "com.samsung.android.email.provider")
    put(art(R.drawable.glyph_public, 0x66D4FF, 0x1D8FE8), "com.sec.android.app.sbrowser")
    put(art(R.drawable.glyph_folder, 0xFFD45E, 0xF2A200), "com.sec.android.app.myfiles", "com.google.android.documentsui", "com.android.documentsui")
    put(art(R.drawable.glyph_contacts, 0xD2A679, 0x94683F), "com.samsung.android.app.contacts", "com.google.android.contacts", "com.android.contacts")
    put(art(R.drawable.glyph_mic, 0xFF7A70, 0xDC2F2A), "com.sec.android.app.voicenote")
    put(art(R.drawable.glyph_edit_note, 0xFFA48A, 0xEE5A2E), "com.samsung.android.app.notes")
    put(art(R.drawable.glyph_music_note, 0xFF7FA6, 0xF0265A), "com.sec.android.app.music")
    put(art(R.drawable.glyph_play_arrow, 0xC98BFF, 0x8338E0), "com.samsung.android.video")
    put(art(R.drawable.glyph_shopping_bag, 0xFF97D0, 0xD93A97), "com.sec.android.app.samsungapps")
    put(art(R.drawable.glyph_partly_cloudy_day, 0x79CBFF, 0x2B7FE6), "com.sec.android.daemonapp")
    put(art(R.drawable.glyph_check_circle, 0x7C9BFF, 0x3F5FE0), "com.samsung.android.app.reminder")
    put(art(R.drawable.glyph_favorite, 0x5CDDB4, 0x12A77C), "com.sec.android.app.shealth")
    put(art(R.drawable.glyph_wallet, 0x5B7CFF, 0x2440C8, 0x8FA6FF), "com.samsung.android.spay")
    put(art(R.drawable.glyph_game, 0xB07CFF, 0x6A35D9), "com.samsung.android.game.gamehome")
}

private val CALENDARS = setOf("com.samsung.android.calendar", "com.google.android.calendar", "com.android.calendar")
private fun isCalendar(packageName: String) = packageName in CALENDARS
fun hasArtwork(packageName: String) = packageName in ARTWORK || isCalendar(packageName)

/** Draws our icon for [packageName] over the whole of [canvas]; false when it has none. */
fun drawArtwork(context: Context, packageName: String, canvas: Canvas, size: Int, dark: Boolean): Boolean {
    if (isCalendar(packageName)) {
        drawToday(canvas, size, dark)
        return true
    }
    val art = ARTWORK[packageName] ?: return false
    if (dark) drawPlate(canvas, size, true)
    else canvas.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 0f, size.toFloat(), art.top, art.bottom, Shader.TileMode.CLAMP) })
    context.getDrawable(art.glyph)!!.mutate().run {
        if (dark) setTint(art.night)
        val edge = size * 19 / 100
        setBounds(edge, edge, size - edge, size - edge)
        draw(canvas)
    }
    return true
}

fun drawPlate(canvas: Canvas, size: Int, dark: Boolean) {
    val theme = S25Theme.of(dark)
    canvas.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 0f, size.toFloat(), theme.plateTop, theme.plateBottom, Shader.TileMode.CLAMP) })
}

/** A calendar that shows the real date. */
private fun drawToday(canvas: Canvas, size: Int, dark: Boolean) {
    val today = LocalDate.now()
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    drawPlate(canvas, size, dark)
    paint.color = S25Theme.of(dark).today
    paint.textSize = size * .18f
    paint.typeface = Typeface.create(Typeface.DEFAULT, 600, false)
    canvas.drawText(today.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()).uppercase(), size / 2f, size * .29f, paint)
    paint.color = S25Theme.of(dark).ink
    paint.textSize = size * .54f
    paint.typeface = Typeface.create(Typeface.DEFAULT, 400, false)
    canvas.drawText(today.dayOfMonth.toString(), size / 2f, size * .8f, paint)
}

/**
 * Icons from before Android 8 come in any shape. One that fills its square or circle grows to fill the whole icon, on
 * its own edge color; a loose drawing sits on a white plate.
 */
fun drawOldIcon(icon: Drawable, canvas: Canvas, size: Int) {
    val raw = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    icon.setBounds(0, 0, size, size)
    icon.draw(Canvas(raw))
    val pixels = IntArray(size * size).also { raw.getPixels(it, 0, size, 0, 0, size, size) }
    val solid = pixels.indices.filter { Color.alpha(pixels[it]) > 200 }
    drawPlate(canvas, size, false)
    if (solid.isEmpty()) return
    canvas.save()
    val box = Rect(solid.minOf { it % size }, solid.first() / size, solid.maxOf { it % size } + 1, solid.last() / size + 1)
    val square = minOf(box.width(), box.height()) > maxOf(box.width(), box.height()) * .9f
    val fills = square && solid.size > box.width() * box.height() * .74f // a circle covers 79% of its square
    val round = fills && solid.size < box.width() * box.height() * .85f
    val margin = if (round) size / 20 else 2 // round icons often have a shadow painted along their edge
    var inset = size * .16f
    if (fills) {
        // The first and last solid pixel of each row are the edge.
        val edge = solid.groupBy { it / size }.values.flatMap { listOf(pixels[it[minOf(margin, it.lastIndex)]], pixels[it[maxOf(0, it.lastIndex - margin)]]) }
        fun mean(channel: (Int) -> Int) = edge.sumOf(channel) / edge.size
        canvas.drawColor(Color.rgb(mean(Color::red), mean(Color::green), mean(Color::blue)))
        inset = 0f
        if (round) canvas.clipPath(Path().apply { addCircle(size / 2f, size / 2f, size / 2f - margin, Path.Direction.CW) })
    }
    val scale = (size - 2 * inset) / maxOf(box.width(), box.height())
    canvas.translate(size / 2f - box.exactCenterX() * scale, size / 2f - box.exactCenterY() * scale)
    canvas.scale(scale, scale)
    canvas.drawBitmap(raw, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    canvas.restore()
}
