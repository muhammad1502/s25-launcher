package io.github.muhammad1502.launcher

import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sign

/**
 * Apple's published SwiftUI spring presets. Apple describes a spring by duration and bounce; Compose by stiffness and
 * damping ratio. With mass 1 (WWDC23 "Animate with springs"): stiffness = (2π / duration)², damping ratio = 1 - bounce.
 * Compose drops these to nothing when "Remove animations" is on in the phone's settings.
 */
object Motion {
    fun <T> apple(duration: Float, bounce: Float): SpringSpec<T> =
        (2 * PI.toFloat() / duration).let { spring(dampingRatio = 1 - bounce, stiffness = it * it) }

    /** Animation.smooth */
    fun <T> smooth() = apple<T>(.5f, 0f)
    /** Animation.snappy */
    fun <T> snappy() = apple<T>(.5f, .15f)
    /** Animation.bouncy */
    fun <T> bouncy() = apple<T>(.5f, .3f)
    /** Animation.interactiveSpring: response 0.15, damping fraction 0.86 */
    fun <T> interactive() = apple<T>(.15f, .14f)

    /** UILongPressGestureRecognizer.minimumPressDuration */
    const val LONG_PRESS_MS = 500L
    const val JIGGLE_MS = 280
}

/** How far content follows a finger that has pulled it [x] past its end, as UIScrollView does it. */
fun rubberBand(x: Float, size: Float) = (1 - 1 / (abs(x) * .55f / size + 1)) * size * sign(x)

/** Replaces Android's overscroll stretch with a rubber band that springs back. */
class RubberBand(private val size: () -> Float) : NestedScrollConnection {
    private var pull by mutableFloatStateOf(0f)
    val offset get() = rubberBand(pull, size())

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (pull == 0f || sign(available.x) == sign(pull)) return Offset.Zero
        val used = if (abs(available.x) > abs(pull)) -pull else available.x
        pull += used
        return Offset(used, 0f)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || available.x == 0f) return Offset.Zero
        pull += available.x
        return Offset(available.x, 0f)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (pull == 0f) return Velocity.Zero
        animate(pull, 0f, available.x, Motion.smooth()) { value, _ -> pull = value }
        return available
    }
}
