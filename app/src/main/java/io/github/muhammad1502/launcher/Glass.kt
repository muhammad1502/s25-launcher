package io.github.muhammad1502.launcher

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import com.kyant.backdrop.shadow.Shadow
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.tanh

/** Direction the light on glass edges comes from, in degrees. */
val LocalLight = compositionLocalOf<FloatState> { mutableFloatStateOf(45f) }

/** Turns the light as the phone tilts. Moves in 2° steps so a phone lying still redraws nothing. */
@Composable
fun rememberTiltLight(): FloatState {
    val context = LocalContext.current
    val angle = remember { mutableFloatStateOf(45f) }
    LifecycleResumeEffect(Unit) {
        val sensors = context.getSystemService(SensorManager::class.java)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val next = 45f + (event.values[0] / SensorManager.GRAVITY_EARTH).coerceIn(-1f, 1f) * 60f
                if (abs(next - angle.floatValue) > 2f) angle.floatValue += (next - angle.floatValue) * .3f
            }
            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }
        sensors.getDefaultSensor(Sensor.TYPE_GRAVITY)?.let { sensors.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI) }
        onPauseOrDispose { sensors.unregisterListener(listener) }
    }
    return angle
}

/**
 * Liquid Glass: bends and brightens [backdrop] rather than just frosting it. [thickness] is 1 for small controls and more
 * for panels, which Apple gives a deeper shadow, stronger lensing and softer light. [presence] materializes the glass by
 * ramping the bending, instead of fading it in.
 */
@Composable
fun Modifier.glass(
    backdrop: Backdrop,
    shape: Shape,
    thickness: Float = 1f,
    tint: Color = Color.White.copy(alpha = .1f),
    presence: () -> Float = { 1f },
    layer: (GraphicsLayerScope.() -> Unit)? = null,
    glow: (DrawScope.() -> Unit)? = null,
): Modifier {
    val light = LocalLight.current
    return drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            val p = presence().coerceIn(0f, 1f)
            vibrancy()
            blur(4.dp.toPx() * thickness * thickness * p)
            lens(12.dp.toPx() * thickness * p, 24.dp.toPx() * thickness * p)
        },
        highlight = { Highlight(width = 1.dp, alpha = presence().coerceIn(0f, 1f), style = HighlightStyle.Default(angle = light.floatValue)) },
        shadow = { Shadow(radius = 16.dp * thickness, color = Color.Black.copy(alpha = .1f * thickness), alpha = presence().coerceIn(0f, 1f)) },
        layerBlock = layer,
        onDrawSurface = { drawRect(tint); glow?.invoke(this) },
    )
}

/** A glass button that swells and lights up under the finger, leans after it like gel, and wobbles back when let go. */
@Composable
fun GlassButton(
    onClick: () -> Unit,
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    tint: Color = Color.White.copy(alpha = .1f),
    content: @Composable BoxScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    val press = remember { Animatable(0f) }
    val pull = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val touch = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    Box(
        modifier
            .glass(
                backdrop, shape, tint = tint,
                layer = {
                    val grow = press.value * 5.dp.toPx() / size.height
                    val reach = size.minDimension
                    val x = tanh(pull.value.x / reach * .3f)
                    val y = tanh(pull.value.y / reach * .3f)
                    translationX = x * reach * .25f
                    translationY = y * reach * .25f
                    // Stretches along the pull and thins across it, so it seems to keep its volume.
                    scaleX = 1 + grow + (abs(x) - abs(y)) * .08f
                    scaleY = 1 + grow + (abs(y) - abs(x)) * .08f
                },
                glow = {
                    if (press.value > 0f) drawRect(
                        Brush.radialGradient(
                            listOf(Color.White.copy(alpha = .4f * press.value.coerceIn(0f, 1f)), Color.Transparent),
                            center = touch.value, radius = size.maxDimension * .8f,
                        ),
                    )
                },
            )
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    scope.launch { touch.snapTo(down.position) }
                    scope.launch { press.animateTo(1f, Motion.interactive()) }
                    while (true) {
                        val change = awaitPointerEvent().changes.find { it.id == down.id } ?: break
                        if (!change.pressed) break
                        scope.launch { touch.snapTo(change.position); pull.snapTo(change.position - down.position) }
                    }
                    scope.launch { press.animateTo(0f, Motion.bouncy()) }
                    scope.launch { pull.animateTo(Offset.Zero, Motion.bouncy()) }
                }
            }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content,
    )
}
