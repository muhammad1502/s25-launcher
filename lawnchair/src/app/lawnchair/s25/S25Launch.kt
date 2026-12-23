package app.lawnchair.s25

import android.animation.ValueAnimator
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.provider.Settings
import android.util.LruCache
import android.util.TypedValue
import android.view.Choreographer
import android.view.RoundedCorner
import android.view.View
import android.view.animation.AnimationUtils
import android.view.animation.Transformation
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import app.lawnchair.util.checkSamsungStock
import com.android.launcher3.BubbleTextView
import com.android.launcher3.Launcher
import com.android.launcher3.LauncherAnimUtils.HOTSEAT_SCALE_PROPERTY_FACTORY
import com.android.launcher3.LauncherAnimUtils.SCALE_INDEX_APP
import com.android.launcher3.LauncherAnimUtils.WORKSPACE_SCALE_PROPERTY_FACTORY
import com.android.launcher3.LauncherState
import com.android.launcher3.folder.Folder
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.shortcuts.DeepShortcutTextView
import com.android.launcher3.util.Executors.UI_HELPER_EXECUTOR
import com.android.launcher3.views.FloatingIconView
import com.android.launcher3.views.FloatingIconViewCompanion.setPropertiesVisible
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * An icon turning into its app and back. One UI animates the windows of apps its own way: it reads the place of the icon
 * and ignores it, and Android 17 drops the animation a launcher asks for. So Home draws a card growing out of the icon, and
 * starts the app when the card is nearly as large as the window that One UI then fades in, still growing, on top of it.
 */
private class S25Flight(private val launcher: Launcher) : Drawable() {
    private val spot = RectF()
    private val far = RectF()
    private val now = RectF()
    private val inView = Rect()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var icon: View? = null
    private var picture: Bitmap? = null
    var isOpening = false
        private set
    private var color = 0
    private val colors = LruCache<ComponentName, Int>(64)
    /** From 0, the icon in its place, to 1, the app. */
    private val progress = FloatValueHolder(0f)
    private val spring = SpringAnimation(progress).apply {
        minimumVisibleChange = .001f
        spring = SpringForce()
        addUpdateListener { _, _, _ -> invalidateSelf() }
    }

    // The way back, in pixels and seconds: middle, width and height of the card, and how fast each changes.
    private val place = FloatArray(4)
    private val speed = FloatArray(4)
    private val goal = FloatArray(4)
    private var isSwipe = false
    private var time = 0f
    private var lastFrame = 0L
    private val frame = Choreographer.FrameCallback(::land)

    /** The card grows out of [view]. It stays until the app covers it, or Home would flash in between. */
    fun open(view: View) {
        if (!show(view)) return
        isOpening = true
        val layer = launcher.dragLayer
        far.set(0f, 0f, layer.width.toFloat(), layer.height.toFloat())
        progress.value = 0f
        spring.spring.setStiffness(S25Motion.appOpening.stiffness).setDampingRatio(S25Motion.appOpening.damping)
        spring.animateToFinalPosition(1f)
    }

    /**
     * The card shrinks into [view]. After a swipe up One UI drops the window of the app to the same place whatever icon it
     * belongs to, fading it on the way. The card moves along underneath, and goes on to the icon as the window fades.
     */
    fun land(view: View, isSwipe: Boolean) {
        if (!show(view)) return
        isOpening = false
        this.isSwipe = isSwipe
        val width = launcher.dragLayer.width.toFloat()
        val height = launcher.dragLayer.height.toFloat()
        speed.fill(0f)
        if (isSwipe) {
            set(place, width / 2, height * S25Motion.SWIPED_Y, width * S25Motion.SWIPED_WIDTH, height * S25Motion.SWIPED_HEIGHT)
            speed[1] = height * S25Motion.SWIPED_SPEED
        } else {
            set(place, width / 2, height / 2, width, height)
        }
        time = 0f
        lastFrame = 0
        Choreographer.getInstance().postFrameCallback(frame)
    }

    private fun land(now: Long) {
        val icon = icon ?: return
        val layer = launcher.dragLayer
        // Home is still coming forward, and its icons with it.
        FloatingIconView.getLocationBoundsForView(launcher, icon, false, spot, inView)
        val steps = if (lastFrame == 0L) 0 else ((now - lastFrame) / 1_000_000).toInt().coerceIn(1, 50)
        lastFrame = now
        repeat(steps) {
            val follows = isSwipe && time < S25Motion.FOLLOW_S
            if (follows) set(goal, layer.width / 2f, layer.height * S25Motion.DROP_Y, layer.width * S25Motion.DROP_WIDTH, layer.width * S25Motion.DROP_WIDTH)
            else set(goal, spot.centerX(), spot.centerY(), spot.width(), spot.height())
            for (i in place.indices) {
                val pull = when {
                    !follows -> S25Motion.appLanding.stiffness
                    i == 3 -> S25Motion.DROP_HEIGHT_PULL
                    else -> S25Motion.DROP_PULL
                }
                val drag = 2 * sqrt(pull) * if (follows) 1f else S25Motion.appLanding.damping
                speed[i] += (pull * (goal[i] - place[i]) - drag * speed[i]) * STEP
                place[i] += speed[i] * STEP
            }
            // The window is never wider than high, nor is the icon.
            if (place[3] < place[2]) {
                place[3] = place[2]
                speed[3] = speed[2]
            }
            time += STEP
        }
        val isThere = !(isSwipe && time < S25Motion.FOLLOW_S) && place.indices.all { abs(goal[it] - place[it]) < .5f && abs(speed[it]) < 20 }
        if (isThere || time > 2) return end()
        invalidateSelf()
        Choreographer.getInstance().postFrameCallback(frame)
    }

    private fun set(all: FloatArray, x: Float, y: Float, width: Float, height: Float) {
        all[0] = x
        all[1] = y
        all[2] = width
        all[3] = height
    }

    private fun show(view: View): Boolean {
        end()
        FloatingIconView.getLocationBoundsForView(launcher, view, false, spot, inView)
        val layer = launcher.dragLayer
        if (inView.isEmpty || layer.width == 0) return false
        picture = runCatching {
            createBitmap(inView.width() * SHARP, inView.height() * SHARP).applyCanvas {
                scale(SHARP.toFloat(), SHARP.toFloat())
                translate(-inView.left.toFloat(), -inView.top.toFloat())
                view.draw(this)
            }
        }.getOrNull() ?: return false
        color = openingColor(view)
        icon = view
        setPropertiesVisible(view, false)
        setBounds(0, 0, layer.width, layer.height)
        layer.overlay.add(this)
        return true
    }

    fun end() {
        val view = icon ?: return
        icon = null
        spring.cancel()
        Choreographer.getInstance().removeFrameCallback(frame)
        setPropertiesVisible(view, true)
        launcher.dragLayer.overlay.remove(this)
        picture = null
    }

    override fun draw(canvas: Canvas) {
        val picture = picture ?: return
        val full = launcher.dragLayer.width.toFloat()
        val shown = if (isOpening) {
            val at = progress.value
            now.set(
                lerp(spot.left, far.left, at), lerp(spot.top, far.top, at),
                lerp(spot.right, far.right, at), lerp(spot.bottom, far.bottom, at),
            )
            at * 4
        } else {
            now.set(place[0] - place[2] / 2, place[1] - place[3] / 2, place[0] + place[2] / 2, place[1] + place[3] / 2)
            if (isSwipe) (time - S25Motion.FOLLOW_S) / S25Motion.WINDOW_FADE_S + .5f else 1f
        }.coerceIn(0f, 1f)
        // From 0, an icon, to 1, as wide as the screen.
        val size = ((now.width() - spot.width()) / (full - spot.width())).coerceIn(0f, 1f)
        val screen = launcher.dragLayer.rootWindowInsets?.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius ?: 0
        paint.color = color
        paint.alpha = (255 * shown).toInt()
        canvas.save()
        canvas.translate(now.left, now.top)
        canvas.drawPath(s25Path(now.width(), now.height(), lerp(spot.width() * S25Style.ICON_CORNER, screen.toFloat(), size)), paint)
        canvas.restore()
        // The icon is as wide as the card, and dissolves into it as that grows.
        paint.alpha = (255 * (1 - size / S25Motion.ICON_GONE).coerceIn(0f, 1f) * if (isOpening) 1f else shown).toInt()
        val half = now.width() / 2
        now.set(now.centerX() - half, now.centerY() - half, now.centerX() + half, now.centerY() + half)
        canvas.drawBitmap(picture, null, now, paint)
    }

    /** What the app opens with before it has drawn anything, so it is hard to tell where the card ends and the app begins. */
    private fun openingColor(view: View): Int {
        val app = (view.tag as? ItemInfo)?.targetComponent ?: return S25Theme.of(launcher).sheet
        val plain = S25Theme.of(launcher).sheet
        return colors[app] ?: plain.also {
            UI_HELPER_EXECUTOR.execute {
                val found = themeColor(app) ?: plain
                colors.put(app, found)
                view.post { if (icon === view) { color = found; invalidateSelf() } }
            }
        }
    }

    /** Slow: it opens the other app's resources. */
    private fun themeColor(app: ComponentName): Int? = runCatching {
        val context = launcher.createPackageContext(app.packageName, 0)
        context.setTheme(launcher.packageManager.getActivityInfo(app, 0).themeResource)
        val value = TypedValue()
        // In the order in which Android picks the color of the opening screen.
        listOf(android.R.attr.windowSplashScreenBackground, android.R.attr.windowBackground, android.R.attr.colorBackground).firstNotNullOfOrNull {
            if (!context.theme.resolveAttribute(it, value, true)) return@firstNotNullOfOrNull null
            val color = when {
                value.type in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT -> value.data
                value.resourceId == 0 -> 0
                else -> context.getDrawable(value.resourceId)?.toBitmap(9, 9)?.getPixel(4, 4) ?: 0
            }
            if (Color.alpha(color) != 0) ColorUtils.setAlphaComponent(color, 255) else null
        }
    }.getOrNull()

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: ColorFilter?) = Unit
    @Deprecated("Android ignores it", ReplaceWith("PixelFormat.TRANSLUCENT"))
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    private companion object {
        /** The icon is shown larger than it is on Home. */
        const val SHARP = 2
        /** In seconds. */
        const val STEP = .001f
    }
}

/** As on iOS, Home moves back while an app opens in front of it, and comes forward again on return. */
class S25Launch(private val launcher: Launcher) {
    private val flight = S25Flight(launcher)
    private val scale = FloatValueHolder(1f)
    private val spring = SpringAnimation(scale).apply {
        minimumVisibleChange = .0005f
        spring = SpringForce().setStiffness(S25Motion.home.stiffness).setDampingRatio(S25Motion.home.damping)
        addUpdateListener { _, value, _ -> apply(value) }
    }

    /** Whether Home draws [from] turning into its app. */
    fun flies(from: View?) = checkSamsungStock() && from is BubbleTextView && from !is DeepShortcutTextView && from.icon != null && ValueAnimator.areAnimatorsEnabled()

    /** As [leave], and [start]s the app once its picture has grown, or its window would fade in over the picture halfway. */
    fun leave(from: View?, start: () -> Boolean) {
        if (isStarting) return
        isStarting = true
        val wasResumed = launcher.hasBeenResumed()
        flight.open(from!!)
        leave(from)
        launcher.dragLayer.postDelayed({
            isStarting = false
            // Launcher keeps a start for its next resume, and after the screen went off that would open the app out of nowhere.
            val gone = wasResumed && !launcher.hasBeenResumed()
            if (gone || !start()) { flight.end(); back() }
        }, S25Motion.APP_START_MS)
    }

    private var isStarting = false

    /** An app is opening. What is in front of Home, the drawer or a folder, stays as it is. */
    fun leave(from: View?) {
        opened = from?.tag as? ItemInfo
        if (launcher.isInState(LauncherState.NORMAL) && Folder.getOpen(launcher) == null) {
            spring.animateToFinalPosition(S25Motion.HOME_BEHIND)
        }
        // An app in a small window, or one that never comes, leaves Home where it is.
        launcher.dragLayer.run {
            removeCallbacks(settle)
            postDelayed(settle, S25Motion.OPENING_LIMIT_MS)
        }
    }

    private val settle = Runnable {
        flight.end()
        if (launcher.hasBeenResumed()) back()
    }

    /** A finger on Home may move it, and the flying icon would not know. */
    fun touched() {
        if (!flight.isOpening) flight.end()
    }

    /** Home can't be seen any more. [isCovered] when that is because of an app, not because the screen went off. */
    fun away(isCovered: Boolean) {
        zoom.stop()
        wasCovered = isCovered
        wasCalled = false
        launcher.dragLayer.removeCallbacks(settle)
        flight.end()
        spring.cancel()
        apply(S25Motion.HOME_BEHIND)
    }

    /** Puts Home at [value] at once, for something else in front of it that moves with a finger. */
    fun show(value: Float) {
        spring.cancel()
        apply(value)
    }

    /** The last app opened from Home, until Home is back. */
    private var opened: ItemInfo? = null
    private var wasCovered = false
    private var wasCalled = false
    private val zoom = S25Unzoom(launcher)

    /** Home was asked for, by a swipe up or the Home button. One UI then moves only the app. */
    fun called() { wasCalled = true }

    /** Home is in front again. After Back it makes the same moves as after a swipe up. [find] looks for the icon of an app. */
    fun returned(find: (ItemInfo) -> View?) {
        if (wasCovered && !wasCalled && checkSamsungStock() && ValueAnimator.areAnimatorsEnabled()) {
            zoom.start()
            opened?.let { land(find(it), isSwipe = false) }
        }
        wasCovered = false
        opened = null
    }

    private var isNew = true

    fun back() {
        // The scales outlive the activity: after a change of theme the old one would leave its own to the new one.
        if (isNew) apply(1f)
        isNew = false
        if (scale.value != 1f || spring.isRunning) spring.animateToFinalPosition(1f)
    }

    /** The app that was open goes to its icon [to], if Home shows it. */
    fun land(to: View?, isSwipe: Boolean) {
        if (to is BubbleTextView) flight.land(to, isSwipe) else flight.end()
    }

    private fun apply(value: Float) {
        scale.value = value
        val workspace = launcher.workspace ?: return
        val dots = workspace.pageIndicator as? View
        workspace.setPivotToScaleWithSelf(launcher.hotseat)
        WORKSPACE_SCALE_PROPERTY_FACTORY.get(SCALE_INDEX_APP).set(workspace, value)
        HOTSEAT_SCALE_PROPERTY_FACTORY.get(SCALE_INDEX_APP).set(launcher.hotseat, value)
        dots?.let {
            workspace.setPivotToScaleWithSelf(it)
            it.scaleX = value
            it.scaleY = value
        }
    }
}

/**
 * When an app closes by itself, One UI shrinks the whole window of Home from twice its size. No app may change that, so
 * Home runs the same animation the other way round inside its window, and what is left is only the fading in.
 */
private class S25Unzoom(private val launcher: Launcher) : Choreographer.FrameCallback {
    private val animation = launcher.resources.getIdentifier("samsung_wallpaper_open_enter", "anim", "android")
        .takeIf { it != 0 }?.let { id -> runCatching { AnimationUtils.loadAnimation(launcher, id) }.getOrNull() }
    private val now = Transformation()
    private val values = FloatArray(9)
    private var began = 0L
    private var speed = 1f

    fun start() {
        stop()
        val layer = launcher.dragLayer
        speed = Settings.Global.getFloat(launcher.contentResolver, Settings.Global.TRANSITION_ANIMATION_SCALE, 1f)
        if (animation == null || speed == 0f || layer.width == 0) return
        animation.reset()
        animation.initialize(layer.width, layer.height, layer.width, layer.height)
        animation.startTime = 0
        began = 0
        show(0)
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        val time = frameTimeNanos / 1_000_000
        if (began == 0L) began = time + S25Motion.RETURN_LAG_MS
        if (show(((time - began) / speed).toLong().coerceAtLeast(0))) Choreographer.getInstance().postFrameCallback(this) else stop()
    }

    /** False when it is over. */
    private fun show(time: Long): Boolean {
        now.clear()
        val goesOn = animation!!.getTransformation(time, now)
        now.matrix.getValues(values)
        apply(values[Matrix.MSCALE_X])
        return goesOn
    }

    fun stop() {
        Choreographer.getInstance().removeFrameCallback(this)
        apply(1f)
    }

    private fun apply(scale: Float) = launcher.dragLayer.run {
        if (S25Backdrop.windowScale == scale) return
        S25Backdrop.windowScale = scale
        pivotX = width / 2f
        pivotY = height / 2f
        scaleX = 1 / scale
        scaleY = 1 / scale
    }
}

private fun lerp(from: Float, to: Float, at: Float) = from + (to - from) * at
