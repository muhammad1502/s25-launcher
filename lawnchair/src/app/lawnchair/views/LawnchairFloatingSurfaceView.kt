package app.lawnchair.views

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.util.Log
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewTreeObserver.OnGlobalLayoutListener
import androidx.core.graphics.createBitmap
import app.lawnchair.LawnchairLauncher
import app.lawnchair.launcher
import com.android.launcher3.AbstractFloatingView
import com.android.launcher3.GestureNavContract
import com.android.launcher3.Insettable
import com.android.launcher3.R
import com.android.launcher3.Utilities
import com.android.launcher3.util.Executors
import com.android.launcher3.util.window.RefreshRateTracker.Companion.getSingleFrameMs
import com.android.launcher3.views.FloatingIconView.getLocationBoundsForView
import com.android.launcher3.views.FloatingIconViewCompanion.setPropertiesVisible
import kotlin.math.roundToInt

class LawnchairFloatingSurfaceView @JvmOverloads constructor(
    context: Context?,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : AbstractFloatingView(context, attrs, defStyleAttr),
    OnGlobalLayoutListener,
    Insettable,
    SurfaceHolder.Callback2 {
    private val mTmpPosition = RectF()

    private val mLauncher: LawnchairLauncher = context!!.launcher
    private val mIconPosition = RectF()
    private val mDeviceProfile = mLauncher.deviceProfile

    private val mIconBounds: Rect = Rect()
    private val mRemoveViewRunnable = Runnable { this.removeViewFromParent() }

    private val mSurfaceView: SurfaceView = SurfaceView(context)

    private var mIcon: View? = null
    private var mIconBitmap: Bitmap? = null
    private var mContract: GestureNavContract? = null

    init {
        mSurfaceView.setLayerType(LAYER_TYPE_HARDWARE, null)
        mSurfaceView.setZOrderOnTop(true)

        mSurfaceView.holder.setFormat(PixelFormat.TRANSLUCENT)
        mSurfaceView.holder.addCallback(this)

        mIsOpen = true
        addView(mSurfaceView)
    }

    override fun handleClose(animate: Boolean) {
        setCurrentIconVisible(true)
        mLauncher.viewCache.recycleView(R.layout.floating_surface_view, this)
        mContract = null
        mIcon = null
        mIsOpen = false

        // Remove after some time, to avoid flickering
        Executors.MAIN_EXECUTOR.handler.postDelayed(
            mRemoveViewRunnable,
            mLauncher.getSingleFrameMs().toLong(),
        )
    }

    private fun removeViewFromParent() {
        if (mIconBitmap != null) {
            mIconBitmap!!.recycle()
            mIconBitmap = null
        }
        mLauncher.dragLayer.removeViewInLayout(this)
    }

    private fun removeViewImmediate() {
        // Cancel any pending remove
        Executors.MAIN_EXECUTOR.handler.removeCallbacks(mRemoveViewRunnable)
        // Remove unconditionally, matching FloatingSurfaceView. isAttachedToWindow can be false
        // while the view is still a child of the drag layer: onNewIntent is delivered inside
        // performResumeActivity, when the window may still be re-attaching. Skipping the removal
        // in that window leaves the view with a parent, and the next show() crashes on addView
        // with "The specified child already has a parent".
        removeViewFromParent()
    }

    override fun isOfType(type: Int): Boolean {
        return (type and TYPE_ICON_SURFACE) != 0
    }

    override fun onControllerInterceptTouchEvent(ev: MotionEvent?): Boolean {
        close(false)
        removeViewImmediate()
        return false
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        getViewTreeObserver().addOnGlobalLayoutListener(this)
        updateIconLocation()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        getViewTreeObserver().removeOnGlobalLayoutListener(this)
        setCurrentIconVisible(true)
    }

    override fun onGlobalLayout() {
        updateIconLocation()
    }

    fun getIcon(): View? {
        return mLauncher.getFirstHomeElementForAppClose(
            null, /* StableViewInfo */
            mContract!!.componentName.packageName,
            mContract!!.user,
        )
    }

    override fun setInsets(insets: Rect?) {}

    private fun updateIconLocation() {
        if (mContract == null) {
            return
        }

        synchronized(this) {
            val icon = getIcon()

            val iconChanged = mIcon !== icon
            if (iconChanged) {
                setCurrentIconVisible(true)
                mIcon = icon
                setCurrentIconVisible(false)
            }

            if (icon != null) {
                getLocationBoundsForView(mLauncher, icon, false, mTmpPosition, mIconBounds)
                if (mTmpPosition != mIconPosition) {
                    mIconPosition.set(mTmpPosition)
                    updateSurfaceViewLayout()
                }
            }

            sendIconInfo()

            if (mIcon != null && iconChanged && !mIconBounds.isEmpty) {
                if (mIconBitmap == null || mIconBitmap!!.getWidth() != mIconBounds.width() || mIconBitmap!!.getHeight() != mIconBounds.height()) {
                    if (mIconBitmap != null) mIconBitmap!!.recycle()
                    mIconBitmap = createBitmap(
                        mIconBounds.width(),
                        mIconBounds.height(),
                        Bitmap.Config.ARGB_8888,
                    )
                }
                postInvalidateIconDrawing()
            }
        }
    }

    private fun postInvalidateIconDrawing() {
        synchronized(this) {
            post {
                if (mIcon == null) return@post
                drawIconOnBitmap()
                drawOnSurface()
            }
        }
    }

    private fun updateSurfaceViewLayout() {
        post {
            val lp = mSurfaceView.layoutParams as LayoutParams
            lp.width = mIconPosition.width().roundToInt()
            lp.height = mIconPosition.height().roundToInt()
            lp.leftMargin = mIconPosition.left.roundToInt()
            lp.topMargin = mIconPosition.top.roundToInt()
        }
    }

    private fun drawIconOnBitmap() {
        if (mIcon != null && !mIconBounds.isEmpty) {
            setCurrentIconVisible(true)
            try {
                val c = Canvas(mIconBitmap!!)
                c.translate(-mIconBounds.left.toFloat(), -mIconBounds.top.toFloat())
                mIcon!!.draw(c)
            } catch (t: Throwable) {
                Log.e(this.javaClass.name, "drawIconOnBitmap: ", t)
            }
            setCurrentIconVisible(false)
        }
    }

    private fun sendIconInfo() {
        if (mContract != null && Utilities.ATLEAST_Q) {
            mContract!!.sendEndPosition(mIconPosition, mLauncher, mSurfaceView.surfaceControl)
        }
    }

    override fun surfaceCreated(surfaceHolder: SurfaceHolder) {
        drawOnSurface()
        sendIconInfo()
    }

    override fun surfaceChanged(
        surfaceHolder: SurfaceHolder,
        format: Int,
        width: Int,
        height: Int,
    ) {
        updateIconLocation()
    }

    override fun surfaceDestroyed(surfaceHolder: SurfaceHolder) {}

    override fun surfaceRedrawNeeded(surfaceHolder: SurfaceHolder) {
        drawOnSurface()
    }

    private fun drawOnSurface() {
        val surfaceHolder = mSurfaceView.holder
        if (!surfaceHolder.surface.isValid || mIconBitmap == null) return

        synchronized(this) {
            val c = surfaceHolder.lockHardwareCanvas()
            if (c != null) {
                try {
                    c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                    c.drawBitmap(mIconBitmap!!, 0f, 0f, null)
                } finally {
                    surfaceHolder.unlockCanvasAndPost(c)
                }
            }
        }
    }

    private fun setCurrentIconVisible(isVisible: Boolean) {
        if (mIcon != null) {
            setPropertiesVisible(mIcon, isVisible)
        }
    }

    companion object {
        /**
         * Shows the surfaceView for the provided contract
         */
        fun show(launcher: LawnchairLauncher, contract: GestureNavContract?) {
            val view: LawnchairFloatingSurfaceView =
                launcher.viewCache.getView(
                    R.layout.floating_surface_view,
                    launcher,
                    launcher.dragLayer,
                )
            view.mContract = contract
            view.mIsOpen = true

            view.removeViewImmediate()
            launcher.dragLayer.addView(view)
            view.getIcon()?.let {
                launcher.showFullScreenOverlay(endView = it) {}
            }
        }
    }
}
