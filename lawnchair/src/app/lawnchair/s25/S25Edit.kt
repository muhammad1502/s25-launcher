package app.lawnchair.s25

import android.animation.ValueAnimator
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.Choreographer
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import app.lawnchair.LawnchairLauncher
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import com.android.launcher3.AppWidgetResizeFrame
import com.android.launcher3.CellLayout
import com.android.launcher3.DropTarget
import com.android.launcher3.LauncherState
import com.android.launcher3.R
import com.android.launcher3.ShortcutAndWidgetContainer
import com.android.launcher3.dragndrop.DragController
import com.android.launcher3.dragndrop.DragOptions
import com.android.launcher3.dragndrop.DraggableView
import com.android.launcher3.folder.Folder
import com.android.launcher3.folder.FolderIcon
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.statemanager.StateManager
import com.android.launcher3.touch.ItemLongClickListener
import com.android.launcher3.widget.LauncherAppWidgetHostView
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Editing Home: everything wiggles, has a badge to remove it and can be carried off at once, until Done, the Home button, back,
 * or a tap on an empty spot. Icons and widgets are only turned and drawn over, so the views themselves know nothing of it.
 */
class S25Edit(private val launcher: LawnchairLauncher) :
    Choreographer.FrameCallback, DragController.DragListener, StateManager.StateListener<LauncherState> {
    var on = false
        private set

    private val density = launcher.resources.displayMetrics.density
    private val amount = FloatValueHolder(0f)
    private val spring = SpringAnimation(amount).setSpring(SpringForce()).setMinimumVisibleChange(.005f)
    private val badges = HashMap<View, Badge>()
    /** The groups that cut off what sticks out of their items, as badges do. They stop doing so while editing. */
    private val clipping = HashSet<ViewGroup>()
    private val bar = EditBar()
    private var running = false
    private var drawn = -1f

    init {
        launcher.dragController.addDragListener(this)
        launcher.stateManager.addStateListener(this)
        launcher.dragLayer.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (on && right - left != oldRight - oldLeft) launcher.dragLayer.post(bar::place)
        }
    }

    fun start() {
        if (on || PreferenceManager2.getInstance(launcher).lockHomeScreen.firstCached()) return
        launcher.dragLayer.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        settle(true)
        if (bar.parent == null) launcher.dragLayer.addView(bar)
        bar.place()
    }

    fun stop() {
        if (on) settle(false)
    }

    private fun settle(editing: Boolean) {
        on = editing
        val motion = S25Motion.edit(editing)
        spring.spring.setStiffness(motion.stiffness).setDampingRatio(motion.damping)
        if (ValueAnimator.areAnimatorsEnabled()) spring.animateToFinalPosition(if (editing) 1f else 0f)
        else { spring.cancel(); amount.value = if (editing) 1f else 0f }
        if (!running) Choreographer.getInstance().postFrameCallback(this)
        running = true
    }

    override fun doFrame(nanos: Long) {
        val now = amount.value
        val moves = ValueAnimator.areAnimatorsEnabled()
        // Neighbours turn opposite ways and keep slightly different time, or it looks like the whole page is shaking.
        forEachItem { view ->
            val badge = badges.getOrPut(view) { Badge(view) }
            val group = view.parent as ViewGroup
            unclip(group)
            unclip(group.parent as ViewGroup)
            badge.moveTo(if (badge.onWidget) group else view)
            if (badge.shown != now || badge.onWidget) { badge.shown = now; badge.host?.invalidate() }
            val seed = (view.tag as ItemInfo).id * 0x9E3779B1.toInt() ushr 8
            val period = S25Motion.WIGGLE_MS * (1 + (seed and 0xF) / 100f)
            val degrees = if (view is LauncherAppWidgetHostView) S25Motion.WIDGET_WIGGLE else S25Motion.ICON_WIGGLE
            val turn = sin(2 * PI * ((nanos / 1_000_000.0 % (period * 1000)) / period + (seed ushr 4 and 0xFF) / 255.0)).toFloat()
            view.rotation = if (moves) turn * degrees * now * (if (seed and 0x1000 == 0) 1 else -1) else 0f
        }
        if (drawn != now) { drawn = now; bar.show(now) }
        if (on || spring.isRunning) {
            Choreographer.getInstance().postFrameCallback(this)
        } else {
            running = false
            drawn = -1f
            for ((view, badge) in badges) { badge.moveTo(null); view.rotation = 0f }
            badges.clear()
            clipping.forEach { it.clipChildren = true }
            clipping.clear()
            launcher.dragLayer.removeView(bar)
        }
    }

    private fun unclip(group: ViewGroup) {
        if (group.clipChildren) { group.clipChildren = false; clipping += group }
    }

    /** What is on screen now: the visible pages, the dock and an open folder. */
    private inline fun forEachItem(action: (View) -> Unit) {
        val workspace = launcher.workspace
        val folder = Folder.getOpen(launcher)
        if (folder != null) folder.iconsInReadingOrder.forEach { if (it.tag is ItemInfo) action(it) }
        for (i in -1 until workspace.childCount) {
            val page = workspace.getChildAt(maxOf(i, 0))
            if (i >= 0 && (page.right <= workspace.scrollX || page.left >= workspace.scrollX + workspace.width)) continue
            val items = (if (i < 0) launcher.hotseat.shortcutsAndWidgets else (page as CellLayout).shortcutsAndWidgets) ?: continue
            for (j in 0 until items.childCount) items.getChildAt(j).let { if (it.tag is ItemInfo) action(it) }
        }
    }

    private var down: View? = null
    private var onBadge = false
    private var onEmpty = false
    private var startX = 0f
    private var startY = 0f
    private val slop = ViewConfiguration.get(launcher).scaledTouchSlop
    private val pickUp = Runnable {
        val view = down ?: return@Runnable
        down = null
        // What is carried is a picture of the view, and that should be without the badge.
        badges.remove(view)?.moveTo(null)
        view.rotation = 0f
        if (view.isAttachedToWindow && ItemLongClickListener.canStartDrag(launcher)) {
            ItemLongClickListener.beginDrag(view, launcher, view.tag as ItemInfo, DragOptions())
        }
    }

    /** All touches on [items] while editing, except swipes, which the views around it take away as always. */
    fun onTouch(items: ShortcutAndWidgetContainer, event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.x
                startY = event.y
                down = null
                // The last one is on top. A badge sticks out, so badges come before what they overlap.
                val children = (items.childCount - 1 downTo 0).map(items::getChildAt).filter { it.tag is ItemInfo && it.visibility == View.VISIBLE }
                val badged = children.firstOrNull { badges[it]?.isHit(event.x - it.left, event.y - it.top) == true }
                onBadge = badged != null
                down = badged ?: children.firstOrNull { event.x >= it.left && event.x < it.right && event.y >= it.top && event.y < it.bottom }
                if (down != null && !onBadge) items.postDelayed(pickUp, S25Motion.EDIT_PRESS_MS)
                onEmpty = down == null && Folder.getOpen(launcher) == null
            }

            MotionEvent.ACTION_MOVE -> if (hypot(event.x - startX, event.y - startY) > slop) cancel(items)

            MotionEvent.ACTION_CANCEL -> cancel(items)

            MotionEvent.ACTION_UP -> {
                val view = down
                val wasEmpty = onEmpty
                cancel(items)
                when {
                    view == null -> if (wasEmpty) stop()
                    onBadge -> remove(view)
                    view is FolderIcon -> view.folder.animateOpen()
                    view is LauncherAppWidgetHostView -> (items.parent as? CellLayout)?.let { AppWidgetResizeFrame.showForWidget(view, it) }
                }
            }
        }
    }

    private fun cancel(items: View) {
        items.removeCallbacks(pickUp)
        down = null
        onEmpty = false
    }

    /** With the same way back as dropping it on Remove. */
    private fun remove(view: View) {
        val item = view.tag as ItemInfo
        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        view.animate().scaleX(0f).scaleY(0f).setDuration(S25Motion.REMOVE_MS).withEndAction {
            if (!view.isAttachedToWindow) return@withEndAction
            launcher.dropTargetHandler.run { prepareToUndoDelete(); onDeleteComplete(item, view) }
        }
    }

    override fun onDragStart(dragObject: DropTarget.DragObject, options: DragOptions) {
        if (options.isAccessibleDrag) return
        start()
        bar.carrying = true
    }

    override fun onDragEnd() {
        bar.carrying = false
    }

    override fun onStateTransitionStart(toState: LauncherState) {
        if (toState != LauncherState.NORMAL && toState != LauncherState.SPRING_LOADED) stop()
    }

    /** The round button on the top left corner that removes a thing from Home. */
    private inner class Badge(private val view: View) : Drawable() {
        var shown = -1f
        /** A widget's own outline would cut its badge off, so the group around it draws the badge. */
        val onWidget = view is LauncherAppWidgetHostView
        var host: View? = null
            private set
        private val box = Rect()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 2 * density }
        private var x = 0f
        private var y = 0f

        fun moveTo(new: View?) {
            if (host === new) return
            host?.overlay?.remove(this)
            host = new
            new?.overlay?.add(this)
        }

        override fun draw(canvas: Canvas) {
            if (onWidget) {
                if (view.parent !== host || view.visibility != View.VISIBLE) return
                canvas.save()
                canvas.translate(view.left.toFloat(), view.top.toFloat())
                canvas.concat(view.matrix)
                drawBadge(canvas)
                canvas.restore()
            } else drawBadge(canvas)
        }

        private fun drawBadge(canvas: Canvas) {
            (view as? DraggableView)?.getWorkspaceVisualDragBounds(box) ?: box.set(0, 0, view.width, view.height)
            val inset = (if (onWidget) WIDGET_INSET else INSET) * density
            x = box.left + inset
            y = box.top + inset
            val radius = S25Style.REMOVE / 2 * density * shown
            paint.color = S25Style.REMOVE_FILL
            canvas.drawCircle(x, y, radius, paint)
            paint.color = S25Style.REMOVE_INK
            canvas.drawLine(x - radius * .42f, y, x + radius * .42f, y, paint)
        }

        fun isHit(atX: Float, atY: Float) = hypot(atX - x, atY - y) < S25Style.REMOVE_TOUCH / 2 * density

        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(filter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /** Customize and Done, on both sides of the page dots. */
    private inner class EditBar : FrameLayout(launcher) {
        private val customize = pill(R.string.action_customize, Gravity.START) {
            launcher.showDefaultOptions(launcher.dragLayer.width / 2f, launcher.hotseat.top.toFloat())
        }
        private val done = pill(R.string.s25_done, Gravity.END) { stop() }
        private var shown = 0f
        var carrying = false
            set(value) { field = value; show(shown) }

        private fun pill(label: Int, side: Int, action: () -> Unit) = TextView(context).also {
            it.setText(label)
            it.setTextColor(S25Theme.of(context).ink)
            it.textSize = 15f
            it.typeface = android.graphics.Typeface.create("sans-serif-medium", 0)
            it.gravity = Gravity.CENTER
            it.background = S25Glass(context, text = true, corner = S25Style.PILL / 2)
            S25GlassTracker(it, it::invalidate)
            it.minWidth = (S25Style.PILL_WIDTH * density).toInt()
            it.setPadding((16 * density).toInt(), 0, (16 * density).toInt(), 0)
            it.accessibilityDelegate = object : AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = android.widget.Button::class.java.name
                }
            }
            it.setOnClickListener { if (on && !carrying) action() }
            addView(it, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (S25Style.PILL * density).toInt(), side or Gravity.CENTER_VERTICAL))
        }

        /** In the gap between the last row and the dock. */
        fun place() {
            val height = (S25Style.PILL * density).toInt()
            val edge = (S25Style.EDGE * density).toInt()
            layoutParams = com.android.launcher3.views.BaseDragLayer.LayoutParams(launcher.dragLayer.width - 2 * edge, height).apply {
                customPosition = true
                x = edge
                y = launcher.hotseat.run { top + glassTop } - edge / 2 - height
            }
        }

        fun show(now: Float) {
            shown = now
            val scale = if (carrying) 0f else now
            for (pill in listOf(customize, done)) {
                pill.scaleX = scale
                pill.scaleY = scale
                pill.visibility = if (scale > .01f) VISIBLE else INVISIBLE
            }
        }
    }

    companion object {
        /** From the corner of an icon to the middle of its badge, in dp. */
        private const val INSET = 4f
        /** The same for a widget, whose rounder corner lies further in. */
        private const val WIDGET_INSET = 8f

        /** Of the launcher [context] belongs to, if there is one. */
        @JvmStatic
        tailrec fun of(context: Context?): S25Edit? = when (context) {
            is LawnchairLauncher -> context.edit
            is ContextWrapper -> of(context.baseContext)
            else -> null
        }

        @JvmStatic
        fun isOn(context: Context) = of(context)?.on == true
    }
}
