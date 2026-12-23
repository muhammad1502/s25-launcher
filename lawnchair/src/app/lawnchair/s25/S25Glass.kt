package app.lawnchair.s25

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.util.FloatProperty
import android.util.Log
import android.view.CrossWindowBlurListeners
import android.view.View
import android.view.ViewTreeObserver
import androidx.core.graphics.ColorUtils
import com.android.internal.graphics.drawable.BackgroundBlurDrawable

/**
 * The one glass surface of the launcher: the wallpaper behind it, softened, tinted, bent at the rim and lit on the edge, in a
 * single draw. It stands in for the plain backgrounds Launcher3 uses, which are GradientDrawables it recolors and animates;
 * glass keeps its own colors, so [setColor] only matters for the plain look without a wallpaper picture.
 *
 * @param text whether it carries text, which needs a calmer background than icons do.
 */
class S25Glass @JvmOverloads constructor(context: Context, text: Boolean, corner: Float = S25Style.PANEL_CORNER) : GradientDrawable() {
    /** From 0, for icons, to 1, for text. An opening folder goes from one to the other. */
    var calm = if (text) 1f else 0f
        set(value) { field = value; invalidateSelf() }

    private val density = context.resources.displayMetrics.density
    private val theme = S25Theme.of(context)
    private val lens = Lens()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val place = Matrix()
    private val values = FloatArray(9)
    private var shown = 255
    private val shape = Rect()
    private val oldBox = Rect()

    init {
        cornerRadius = corner * density
        super.setColor(theme.solid)
    }

    /** The colors belong to the theme. */
    override fun setColor(argb: Int) = Unit
    override fun setAlpha(alpha: Int) { shown = alpha; super.setAlpha(alpha) }
    override fun getAlpha() = shown

    override fun draw(canvas: Canvas) = drawIn(canvas, host(), 0, 0)

    /** As [draw], in another shape than its own. */
    fun drawAs(canvas: Canvas, box: RectF, corner: Float) {
        oldBox.set(bounds)
        val oldCorner = cornerRadius
        box.round(shape)
        bounds = shape
        cornerRadius = corner
        draw(canvas)
        bounds = oldBox
        cornerRadius = oldCorner
    }

    /** Draws for a [view] that is not its owner; the canvas is at ([x], [y]) in it. */
    fun drawIn(canvas: Canvas, view: View?, x: Int, y: Int) {
        if (S25Backdrop.plain) return drawPlain(canvas)
        val picture = S25Backdrop.picture
        if (picture == null || !canvas.isHardwareAccelerated) {
            if (view == null || !canvas.isHardwareAccelerated || !drawSystemBlur(canvas, view)) {
                paint.shader = null
                paint.color = theme.solid
                paint.alpha = paint.alpha * shown / 255
                canvas.drawPath(outline(0f), paint)
            }
            return drawRim(canvas)
        }
        place.reset()
        view?.transformMatrixToGlobal(place)
        place.getValues(values)
        // The system may be scaling the window, around its middle, which views know nothing about.
        val window = S25Backdrop.windowScale
        if (window != 1f && view != null) {
            val root = view.rootView
            values[Matrix.MTRANS_X] = root.width / 2f + (values[Matrix.MTRANS_X] - root.width / 2f) * window
            values[Matrix.MTRANS_Y] = root.height / 2f + (values[Matrix.MTRANS_Y] - root.height / 2f) * window
            values[Matrix.MSCALE_X] *= window
            values[Matrix.MSCALE_Y] *= window
        }
        val box = bounds
        paint.alpha = shown
        paint.shader = lens.aim(
            picture, calm, ColorUtils.blendARGB(theme.clearTint, theme.regularTint, calm),
            box.width().toFloat(), box.height().toFloat(), minOf(cornerRadius, box.width() / 2f, box.height() / 2f), density,
            values[Matrix.MTRANS_X] + (x + box.left) * values[Matrix.MSCALE_X], values[Matrix.MTRANS_Y] + (y + box.top) * values[Matrix.MSCALE_Y], values[Matrix.MSCALE_X],
        )
        canvas.save()
        canvas.translate(box.left.toFloat(), box.top.toFloat())
        canvas.drawRect(0f, 0f, box.width().toFloat(), box.height().toFloat(), paint)
        canvas.restore()
    }

    private var blur: BackgroundBlurDrawable? = null
    private var blurRoot: Any? = null

    /** Without a picture of the wallpaper Android can blur what is behind the window. False when it does not, as in battery saver. */
    internal fun drawSystemBlur(canvas: Canvas, view: View): Boolean {
        if (!systemBlurs()) return false
        try {
            val root = view.viewRootImpl ?: return false
            if (root !== blurRoot) {
                blurRoot = root
                blur = root.createBackgroundBlurDrawable()
            }
            blur!!.run {
                setBlurRadius(((S25Style.CLEAR_BLUR + (S25Style.REGULAR_BLUR - S25Style.CLEAR_BLUR) * calm) * density).toInt())
                setCornerRadius(cornerRadius)
                setColor(ColorUtils.blendARGB(theme.clearTint, theme.regularTint, calm))
                // Android draws the blur behind the window, where it would outlive a view that fades away.
                alpha = (shown * shownAlpha(view)).toInt()
                bounds = this@S25Glass.bounds
                draw(canvas)
            }
            return true
        } catch (e: Throwable) { // not part of Android's public interface, so a phone may lack it
            Log.w("S25Glass", "No system blur", e)
            systemBlurFails = true
            return false
        }
    }

    /** Nothing shines through, and a clear line around it instead of light. */
    private fun drawPlain(canvas: Canvas) {
        val half = density
        paint.shader = null
        paint.color = theme.sheet
        paint.alpha = shown
        canvas.drawPath(outline(0f), paint)
        paint.color = theme.ink
        paint.alpha = shown * 3 / 5
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2 * half
        canvas.drawPath(outline(half), paint)
        paint.style = Paint.Style.FILL
    }

    private fun outline(inset: Float) = s25Path(bounds.width() - 2 * inset, bounds.height() - 2 * inset, cornerRadius - inset)
        .apply { offset(bounds.left + inset, bounds.top + inset) }

    override fun getOutline(outline: Outline) {
        if (!bounds.isEmpty) outline.setPath(outline(0f))
        outline.alpha = 0f
    }

    private val rimBox = Rect()
    private var rim: Shader? = null

    private fun drawRim(canvas: Canvas) {
        val box = bounds
        if (box != rimBox) {
            rimBox.set(box)
            rim = LinearGradient(box.left.toFloat(), box.top.toFloat(), box.right.toFloat(), box.bottom.toFloat(), S25Style.Rim, S25Style.RimStops, Shader.TileMode.CLAMP)
        }
        paint.shader = rim
        paint.alpha = shown
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = S25Style.GLASS_EDGE * density
        val half = paint.strokeWidth / 2
        canvas.drawPath(outline(half), paint)
        paint.style = Paint.Style.FILL
    }

    private fun host(): View? {
        var owner: Any? = callback
        while (owner is Drawable) owner = owner.callback
        return owner as? View
    }

    private class Lens {
        private val shader = RuntimeShader(LENS)

        fun aim(picture: S25Backdrop.Picture, calm: Float, tint: Int, width: Float, height: Float, radius: Float, density: Float, x: Float, y: Float, zoom: Float) = shader.apply {
            setInputShader("clear", picture.clear.shader)
            setInputShader("regular", picture.regular.shader)
            setFloatUniform("wallScale", picture.clear.scale, picture.regular.scale)
            setFloatUniform("calm", calm)
            setFloatUniform("origin", x, y)
            setFloatUniform("zoom", zoom)
            setFloatUniform("size", width, height)
            // Apple's continuous corner starts further out than a circle and is flatter. This superellipse is within .4 % of it.
            val reach = if (radius > 0) minOf(REACH, minOf(width, height) / 2 / radius) else 1f
            setFloatUniform("radius", radius * reach)
            setFloatUniform("power", 2 + (POWER - 2) * (reach - 1) / (REACH - 1))
            setFloatUniform("rim", minOf(S25Style.GLASS_RIM * density, minOf(width, height) / 4))
            setFloatUniform("bend", minOf(S25Style.GLASS_BEND * density, minOf(width, height) / 2))
            setFloatUniform("edge", S25Style.GLASS_EDGE * density)
            setFloatUniform("vibrancy", S25Style.GLASS_VIBRANCY)
            setColorUniform("tint", tint)
        }
    }

    companion object {
        @JvmField
        val CALM = object : FloatProperty<S25Glass>("calm") {
            override fun get(glass: S25Glass) = glass.calm
            override fun setValue(glass: S25Glass, value: Float) { glass.calm = value.coerceIn(0f, 1f) }
        }

        private const val REACH = 1.26f
        private const val POWER = 2.66f
        private var systemBlurFails = false

        fun systemBlurs() = !systemBlurFails && try {
            CrossWindowBlurListeners.getInstance().isCrossWindowBlurEnabled
        } catch (e: Throwable) {
            false
        }

        /** How visible [view] is, with everything it is in. */
        internal fun shownAlpha(view: View): Float {
            var alpha = 1f
            var at: View? = view
            while (at != null) {
                alpha *= at.alpha * at.transitionAlpha
                at = at.parent as? View
            }
            return alpha
        }

        /** [d] is the distance to the edge, negative inside; [n] points out of the glass. */
        private const val LENS = """
            uniform shader clear;
            uniform shader regular;
            uniform float2 wallScale;
            uniform float calm;
            uniform float2 origin;
            uniform float zoom;
            uniform float2 size;
            uniform float radius;
            uniform float power;
            uniform float rim;
            uniform float bend;
            uniform float edge;
            uniform float vibrancy;
            layout(color) uniform half4 tint;

            half4 main(float2 p) {
                float2 c = p - size * .5;
                float2 q = abs(c) - size * .5 + radius;
                float2 o = max(q, 0.);
                float d = max(q.x, q.y) - radius;
                float2 n = q.x > q.y ? float2(1., 0.) : float2(0., 1.);
                if (q.x > 0. && q.y > 0.) {
                    float far = max(o.x, o.y);
                    float2 r = o / far;
                    float len = pow(pow(r.x, power) + pow(r.y, power), 1. / power);
                    float2 slope = pow(r / len, float2(power - 1.));
                    d = (far * len - radius) / length(slope);
                    n = normalize(slope);
                }
                float cover = clamp(.5 - d * zoom, 0., 1.);
                if (cover <= 0.) return half4(0.);
                n *= sign(c + .0001);
                float t = clamp(1. + d / rim, 0., 1.);
                float shift = bend * (1. - sqrt(1. - t * t));
                float2 at = origin + (p - n * shift) * zoom;
                half3 color = half3(0.);
                if (calm < 1.) color += clear.eval(at * wallScale.x).rgb * half(1. - calm);
                if (calm > 0.) color += regular.eval(at * wallScale.y).rgb * half(calm);
                half grey = dot(color, half3(.2126, .7152, .0722));
                color = clamp(mix(half3(grey), color, half(vibrancy)), 0., 1.);
                color = mix(color, tint.rgb, tint.a);
                float facing = dot(n, float2(-.7071, -.7071));
                float light = (.12 + .43 * max(facing, 0.) + .2 * max(-facing, 0.)) * smoothstep(-edge * 1.5, -edge * .25, d);
                color = mix(color, half3(1.), half(light));
                return half4(color * cover, cover);
            }
        """
    }
}

/** Glass shows what is behind it, so it has to draw itself again whenever its place on the screen, or how visible it is, changes. */
class S25GlassTracker(private val view: View, private val redraw: Runnable) : View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener, Runnable {
    private val place = Matrix()
    private val last = FloatArray(9)
    private val now = FloatArray(9)
    private var lastAlpha = 1f
    private var observer: ViewTreeObserver? = null

    init {
        view.addOnAttachStateChangeListener(this)
        if (view.isAttachedToWindow) onViewAttachedToWindow(view)
    }

    override fun onViewAttachedToWindow(v: View) {
        observer = view.viewTreeObserver.also { it.addOnPreDrawListener(this) }
        S25Backdrop.addListener(this)
    }

    override fun onViewDetachedFromWindow(v: View) {
        (observer?.takeIf { it.isAlive } ?: view.viewTreeObserver).removeOnPreDrawListener(this)
        S25Backdrop.removeListener(this)
    }

    override fun onPreDraw(): Boolean {
        if (!view.isShown) return true
        if (S25Backdrop.picture == null) {
            val alpha = S25Glass.shownAlpha(view)
            if (alpha != lastAlpha) {
                lastAlpha = alpha
                redraw.run()
            }
            return true
        }
        place.reset()
        view.transformMatrixToGlobal(place)
        place.getValues(now)
        if (!now.contentEquals(last)) {
            now.copyInto(last)
            redraw.run()
        }
        return true
    }

    /** The wallpaper changed. */
    override fun run() = redraw.run()
}

/**
 * The calm wallpaper over the whole screen, behind the drawer. It takes the place of the drawer's own color and fades in
 * with it; any other color, such as one the user picked, is left alone.
 */
class S25Sheet(context: Context) {
    private val theme = S25Theme.of(context)
    private val glass = S25Glass(context, text = true, corner = 0f)
    private val paint = Paint()

    fun covers(color: Int) = color and 0xFFFFFF == theme.sheet and 0xFFFFFF

    /** Whether it shows what is behind the window, which then has to be kept. */
    fun isSeeThrough() = !S25Backdrop.plain && S25Backdrop.picture == null && S25Glass.systemBlurs()

    fun draw(canvas: Canvas, view: View, color: Int) {
        val alpha = Color.alpha(color)
        if (alpha == 0 || !covers(color) || !canvas.isHardwareAccelerated) return
        if (S25Backdrop.plain) return canvas.drawColor(color)
        val picture = S25Backdrop.picture
        if (picture == null) {
            glass.setBounds(0, 0, view.width, view.height)
            glass.alpha = alpha
            if (!glass.drawSystemBlur(canvas, view)) canvas.drawColor(color)
            return
        }
        paint.shader = picture.regular.shader
        paint.alpha = alpha
        canvas.save()
        canvas.scale(1 / picture.regular.scale, 1 / picture.regular.scale)
        canvas.drawRect(0f, 0f, view.width * picture.regular.scale, view.height * picture.regular.scale, paint)
        canvas.restore()
        canvas.drawColor(ColorUtils.setAlphaComponent(theme.regularTint, Color.alpha(theme.regularTint) * alpha / 255))
    }
}
