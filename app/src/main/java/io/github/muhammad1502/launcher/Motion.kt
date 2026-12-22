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
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sign

/**
 * Apple's published SwiftUI spring presets. Apple describes a spring by duration and bounce; Compose by stiffness and
 * damping ratio. With mass 1 (WWDC23 "Animate with springs"): stiffness = (2π / duration)², damping ratio = 1 - bounce.
 * Compose drops these to nothing when "Remove animations" is on in the phone's settings.
 */
object Motion {
    /** [threshold] is how close counts as arrived. Compose's default is 1%, a visible jump on a large panel. */
    fun <T> apple(duration: Float, bounce: Float, threshold: T? = null): SpringSpec<T> =
        (2 * PI.toFloat() / duration).let { spring(dampingRatio = 1 - bounce, stiffness = it * it, threshold) }

    /** Animation.smooth */
    fun <T> smooth(threshold: T? = null) = apple(.5f, 0f, threshold)
    /** Animation.snappy */
    fun <T> snappy(threshold: T? = null) = apple(.5f, .15f, threshold)
    /** Animation.bouncy */
    fun <T> bouncy(threshold: T? = null) = apple(.5f, .3f, threshold)
    /** Panels: everything opens with this one and closes with [close]. */
    fun open() = apple(.5f, .25f, FINE)
    fun close() = apple(.4f, 0f, FINE)
    /** Animation.interactiveSpring: response 0.15, damping fraction 0.86 */
    fun <T> interactive() = apple<T>(.15f, .14f)

    /** UILongPressGestureRecognizer.minimumPressDuration */
    const val LONG_PRESS_MS = 500L
    /** Apple publishes no number for this one; 280 ms is within the range of careful recreations. */
    const val JIGGLE_MS = 280
    // How long a carried icon must hold still before something happens, so icons do not scatter as the finger passes over.
    const val EDIT_PRESS_MS = 150L
    const val MERGE_MS = 400L
    const val TURN_PAGE_MS = 600L
    const val LEAVE_FOLDER_MS = 150L
    /** Long enough to cross the rim of an icon on the way to its middle, or folders are hard to make. */
    const val REARRANGE_MS = 300L

    /** Home stepping back while an app opens over it. The system's own opening animation lasts 336 ms. */
    fun leave() = apple(.34f, 0f, FINE)
    /** After [leave], when no app has come up by then Home returns. */
    const val NOTHING_OPENED_MS = 500L

    // How far things move.
    /** The part of its way in which an opening folder takes over from its icon. */
    const val FOLDER_FADE = .1f
    const val HOME_SHRINK = .1f
    const val WALLPAPER_ZOOM = .08f
    const val PRESS_SHRINK = .06f
    const val ICON_WIGGLE = 1.6f
    const val WIDGET_WIGGLE = .5f
    val WiggleShift = .5.dp
    val ButtonSwell = 4.dp
    /** A sheet rises this far as it appears, and closes when its list is pulled down by [PullToClose]. */
    val SheetRise = 64.dp
    val PullToClose = 80.dp

    /** Threshold for 0..1 progress that drives something as large as the screen. */
    const val FINE = .001f
}

/** How far content follows a finger that has pulled it [x] past its end, as UIScrollView does it. */
fun rubberBand(x: Float, size: Float) = (1 - 1 / (abs(x) * .55f / size + 1)) * size * sign(x)

/** Replaces Android's overscroll stretch with a rubber band that springs back, and that a finger can catch mid-bounce. */
class RubberBand(
    private val vertical: Boolean = false,
    /** Called when let go, with how far it was pulled. */
    private val released: (Float) -> Unit = {},
    private val size: () -> Float,
) : NestedScrollConnection {
    private var pull by mutableFloatStateOf(0f)
    private var back: Job? = null
    val offset get() = rubberBand(pull, size())

    private fun Offset.along() = if (vertical) y else x
    private fun along(value: Float) = if (vertical) Offset(0f, value) else Offset(value, 0f)

    private suspend fun release(velocity: Float) = coroutineScope {
        back = launch { animate(pull, 0f, velocity, Motion.smooth(.5f)) { value, _ -> pull = value } }
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source == NestedScrollSource.UserInput) back?.cancel()
        val move = available.along()
        if (pull == 0f || move == 0f || sign(move) == sign(pull)) return Offset.Zero
        val used = if (abs(move) > abs(pull)) -pull else move
        pull += used
        return along(used)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || available.along() == 0f) return Offset.Zero
        pull += available.along()
        return along(available.along())
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (pull == 0f) return Velocity.Zero
        released(pull)
        release(if (vertical) available.y else available.x)
        return available
    }

    /** A flick that runs into the end of a list bounces off it. Pages always stop on a page, so they have nothing left over. */
    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        if (!vertical || available.y == 0f) return Velocity.Zero
        release(available.y)
        return available
    }
}
