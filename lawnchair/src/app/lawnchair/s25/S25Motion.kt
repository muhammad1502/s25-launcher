package app.lawnchair.s25

import kotlin.math.PI

/**
 * Apple's published spring presets. Apple describes a spring by duration and bounce, Android by stiffness and damping ratio.
 * With mass 1 (WWDC23 "Animate with springs"): stiffness = (2π / duration)², damping ratio = 1 - bounce.
 */
class S25Spring(duration: Float, bounce: Float) {
    val stiffness = (2 * PI.toFloat() / duration).let { it * it }
    /** Launcher3 springs have to be able to bounce; at .98 the bounce is too small to see. */
    val damping = minOf(1 - bounce, SMOOTH)

    companion object {
        const val SMOOTH = .98f
    }
}

/** How everything of the S25 look moves. */
object S25Motion {
    private val Open = S25Spring(.45f, .2f)
    /** Closing has no bounce: what closes has somewhere to be. */
    private val Close = S25Spring(.35f, 0f)

    /** Folders, their contents and Home behind them, so they move as one. */
    @JvmStatic
    fun folder(isOpening: Boolean) = if (isOpening) Open else Close

    // How iOS 18.2 moves apps, read from its own settings by github.com/EthanArbuckle.
    /** Home as an app opens in front of it and as it returns. */
    val home = S25Spring(.7f, .12f)
    /** An icon growing into its app, and the app flying back to its icon. */
    val appOpening = S25Spring(.336f, 0f)
    val appLanding = S25Spring(.55f, .14f)
    /** How long the icon grows before its app starts. */
    const val APP_START_MS = 160L
    /** From the first frame of a returning Home to the start of One UI's animation of its window. */
    const val RETURN_LAG_MS = 20L
    /** How far back Home is while an app is open. */
    const val HOME_BEHIND = .88f
    // How One UI Home drops the window of an app after a swipe up (its PlayerImpl.setupNoTargetAnim, measured on One UI 9), as
    // parts of the screen. It starts where the finger let go, so for that these are the values of an ordinary swipe.
    const val SWIPED_Y = .43f
    const val SWIPED_WIDTH = .66f
    const val SWIPED_HEIGHT = .62f
    const val SWIPED_SPEED = .64f
    const val DROP_Y = .8f
    const val DROP_WIDTH = .104f
    const val DROP_PULL = 16.4f * 16.4f
    const val DROP_HEIGHT_PULL = 30f * 30f
    /** When the card under the window leaves it for the icon, in the middle of the fading, and how long that takes. */
    const val FOLLOW_S = .11f
    const val WINDOW_FADE_S = .05f
    /** How far the card has grown when nothing of the icon is left in it. */
    const val ICON_GONE = .6f
    /** How long the opening picture waits for an app that is slow to start. */
    const val OPENING_LIMIT_MS = 1200L

    /** Badges and buttons popping up as editing starts, and going as it ends. */
    fun edit(isStarting: Boolean) = folder(isStarting)

    /** One wiggle there and back. Apple publishes no number; this is within the range of careful recreations. */
    const val WIGGLE_MS = 280f
    /** In degrees. A widget is larger, so the same turn would move its corners further. */
    const val ICON_WIGGLE = 1.6f
    const val WIDGET_WIGGLE = .5f
    /** How long a finger holds an icon to pick it up while editing, when there is no menu to wait for. */
    const val EDIT_PRESS_MS = 150L
    const val REMOVE_MS = 200L
    /** What is touched gives way a little. */
    const val PRESSED = .94f
}
