package app.lawnchair.s25

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.android.launcher3.R

/** Categories or A–Z, side by side, with a pill under the chosen one that slides over. */
class S25Switch(context: Context) : FrameLayout(context) {
    private val density = resources.displayMetrics.density
    private val theme = S25Theme.of(context)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val at = FloatValueHolder(0f)
    private val spring = SpringAnimation(at).apply {
        minimumVisibleChange = .002f
        val motion = S25Motion.edit(true)
        spring = SpringForce().setStiffness(motion.stiffness).setDampingRatio(motion.damping)
        addUpdateListener { _, _, _ -> invalidate() }
    }
    private var onChoose: ((Int) -> Unit)? = null
    private val choices = listOf(R.string.s25_categories, R.string.s25_a_to_z).mapIndexed { i, label ->
        TextView(context).also {
            it.setText(label)
            it.setTextColor(theme.ink)
            it.textSize = S25Style.TITLE_TEXT
            it.typeface = Typeface.create("sans-serif-medium", 0)
            it.gravity = Gravity.CENTER
            it.setOnClickListener { _ ->
                if (it.isSelected) return@setOnClickListener
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                choose(i, animate = true)
                onChoose?.invoke(i)
            }
        }
    }

    init {
        // As high as a finger needs; what is drawn is as high as the other buttons.
        val half = (S25Style.PILL_WIDTH * density).toInt()
        val high = (S25Style.TOUCH * density).toInt()
        choices.forEachIndexed { i, view ->
            addView(view, LayoutParams(half, high, Gravity.CENTER).apply { if (i == 0) marginEnd = half / 2 else marginStart = half / 2 })
        }
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, high)
        setWillNotDraw(false)
    }

    fun show(chosen: Int, onChoose: (Int) -> Unit) {
        this.onChoose = onChoose
        if (!choices[chosen].isSelected) choose(chosen, animate = false)
    }

    private fun choose(chosen: Int, animate: Boolean) {
        choices.forEachIndexed { i, view -> view.isSelected = i == chosen }
        if (animate) return spring.animateToFinalPosition(chosen.toFloat())
        spring.cancel()
        at.value = chosen.toFloat()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val half = S25Style.PILL_WIDTH * density
        val high = S25Style.PILL * density
        val edge = 2 * density
        val left = width / 2f - half
        val top = (height - high) / 2
        val x = left + half * if (layoutDirection == LAYOUT_DIRECTION_RTL) 1 - at.value else at.value
        paint.color = theme.field
        canvas.drawRoundRect(left, top, left + 2 * half, top + high, high / 2, high / 2, paint)
        paint.color = theme.chosen
        canvas.drawRoundRect(x + edge, top + edge, x + half - edge, top + high - edge, high / 2 - edge, high / 2 - edge, paint)
    }
}
