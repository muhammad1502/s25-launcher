package app.lawnchair.s25

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import com.android.launcher3.allapps.AlphabeticalAppsList

/** The letters along the edge of the drawer. Horizontally, 0 is where the scroll bar would be. */
class S25Index(context: Context) {
    private val density = context.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = S25Theme.of(context).ink
        alpha = 153
        textSize = S25Style.INDEX_TEXT * context.resources.displayMetrics.scaledDensity
        typeface = Typeface.create("sans-serif-medium", 0)
        textAlign = Paint.Align.CENTER
    }
    private var letters = emptyList<String>()
    /** Lawnchair adds the last section twice, to be able to scroll to the very end. */
    private var sections = 0
    private var top = 0f
    private var step = 0f

    fun setSections(apps: AlphabeticalAppsList<*>?, height: Int) {
        val all = apps?.fastScrollerSections.orEmpty()
        if (all.size != sections || letters.indices.any { letters[it] != all[it].sectionName }) {
            sections = all.size
            letters = all.dropLast(1).map { it.sectionName.toString() }
        }
        step = minOf(S25Style.INDEX_STEP * density, height / letters.size.coerceAtLeast(1).toFloat())
        top = (height - step * letters.size) / 2
    }

    /** Whether there is anything to touch at this place. */
    fun isHit(x: Float, y: Int) = letters.isNotEmpty() && x > -S25Style.INDEX_TOUCH * density && y > top - step && y < top + step * (letters.size + 1)

    private fun indexAt(y: Int) = ((y - top) / step).toInt().coerceIn(0, letters.size - 1)
    fun middleOf(y: Int) = top + step * (indexAt(y) + .5f)
    fun progressAt(y: Int) = (indexAt(y) + .5f) / sections

    fun draw(canvas: Canvas) {
        letters.forEachIndexed { i, letter ->
            canvas.drawText(letter, -S25Style.INDEX_INSET * density, top + step * (i + .5f) - (paint.ascent() + paint.descent()) / 2, paint)
        }
    }
}
