package io.github.muhammad1502.launcher

import androidx.compose.animation.core.InfiniteRepeatableSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.toIntSize
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** [clock] counts [JIGGLE_BEATS] wiggles and starts over; [amount] eases the wiggle in and out. */
private class Jiggle(val clock: State<Float>, val amount: State<Float>)
private const val JIGGLE_BEATS = 12

/** Null unless editing. */
private val LocalJiggle = compositionLocalOf<Jiggle?> { null }

@Composable
fun HomeScreen(state: HomeState, pickWallpaper: (alsoLock: Boolean) -> Unit, pickLayout: () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize().background(Style.Shade)) {
    val density = LocalDensity.current
    val top = WindowInsets.statusBars.getTop(density).toFloat()
    val bottom = WindowInsets.navigationBars.getBottom(density).toFloat()
    val geometry = remember(constraints, top, bottom, density) {
        Geometry(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat(), top, bottom, density.density)
    }
    state.geometry = geometry

    val wallpaperLayer = rememberLayerBackdrop()
    val homeLayer = rememberLayerBackdrop()
    val amount = animateFloatAsState(if (state.editing) 1f else 0f, Motion.smooth())
    val moving by remember { derivedStateOf { state.editing || amount.value > .01f } }
    val jiggle = if (moving) {
        val clock = rememberInfiniteTransition().animateFloat(
            0f, JIGGLE_BEATS.toFloat(), InfiniteRepeatableSpec(tween(JIGGLE_BEATS * Motion.JIGGLE_MS, easing = LinearEasing)),
        )
        remember(clock) { Jiggle(clock, amount) }
    } else null

    state.hover?.let { hover ->
        LaunchedEffect(hover, state.hoverTick) {
            delay(state.dwell(hover))
            state.applyHover(hover)
        }
    }

    // Icons under an open folder hold still: nobody sees them, and moving them would blur all of Home again every frame.
    val homeJiggle = remember(jiggle) { jiggle?.let { Jiggle(derivedStateOf { if (state.folder == null) it.clock.value else 0f }, it.amount) } }
    val sharpLayer = rememberLayerBackdrop()
    val sunk by remember { derivedStateOf { state.depth() > 0f } }

    CompositionLocalProvider(LocalLight provides rememberTiltLight { state.depth() > 0f }, LocalSolid provides rememberSolid(), LocalJiggle provides jiggle, LocalInk provides if (state.wallpaper?.bright == true) Style.OnBright else Style.OnDark) {
        Box(Modifier.fillMaxSize().carryGesture(state)) {
            Box(Modifier.fillMaxSize().layerBackdrop(homeLayer)) {
                // Zooms while drawing, outside the blurred picture, so the picture itself never changes.
                Box(Modifier.fillMaxSize().graphicsLayer {}.drawWithContent { scale(1 + Motion.WALLPAPER_ZOOM * state.depth()) { this@drawWithContent.drawContent() } }) {
                    // Below the recorder, so that the screen and the blur zoom one and the same picture of Home and never draw it again.
                    Box(Modifier.fillMaxSize().layerBackdrop(sharpLayer).graphicsLayer { compositingStrategy = if (sunk) CompositingStrategy.Offscreen else CompositingStrategy.Auto }) {
                        Box(Modifier.fillMaxSize().layerBackdrop(wallpaperLayer)) { Wallpaper(state) }
                        Box(
                            Modifier.fillMaxSize().graphicsLayer {
                                val scale = 1 - Motion.HOME_SHRINK * state.away.value
                                scaleX = scale
                                scaleY = scale
                                alpha = 1 - .5f * state.away.value.coerceIn(0f, 1f)
                                compositingStrategy = if (state.away.value != 0f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
                            },
                        ) {
                            CompositionLocalProvider(LocalJiggle provides homeJiggle) {
                                Pages(state, geometry, wallpaperLayer)
                                Pill(state, geometry, wallpaperLayer)
                                Dock(state, geometry, wallpaperLayer)
                            }
                        }
                    }
                    if (sunk) Blurred(sharpLayer) { state.depth() }
                }
                Canvas(Modifier.fillMaxSize()) { drawRect(Style.Veil, alpha = state.depth()) }
            }
            CompositionLocalProvider(LocalInk provides Style.Ink) {
                FolderPanel(state, geometry, homeLayer)
                Search(state, homeLayer)
                WidgetPicker(state, homeLayer)
            }
            MenuPanel(state, geometry, homeLayer, pickWallpaper, pickLayout)
            Carried(state, geometry, homeLayer)
        }
    }
}

/**
 * Home, blurred once and then faded in. Growing the blur radius instead would look much the same and blur the whole
 * screen again on every frame, which does not fit in the 8.3 ms a frame has at 120 Hz.
 */
@Composable
private fun Blurred(home: LayerBackdrop, presence: () -> Float) {
    val layer = rememberGraphicsLayer()
    val blur = with(LocalDensity.current) { Style.HomeBlur.toPx() }.let { remember(it) { BlurEffect(it, it) } }
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = presence(); compositingStrategy = CompositingStrategy.Offscreen }
            .drawBehind {
                layer.renderEffect = blur
                layer.record { drawLayer(home.graphicsLayer) }
                drawLayer(layer)
            },
    )
}

/** How far Home has sunk behind whatever is open on top of it. */
fun HomeState.depth() = maxOf(menuProgress.value, folderProgress.value, maxOf(searchProgress.value, pickProgress.value)).coerceIn(0f, 1f)

/**
 * Long press, then carry. Lives above everything and watches first, so a carry survives its icon moving to another page,
 * the dock or out of a folder, and nothing below scrolls or clicks meanwhile.
 */
private fun Modifier.carryGesture(state: HomeState) = pointerInput(state) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (!state.canCarry) return@awaitEachGesture
        val hit = state.itemAt(down.position)
        // Buttons, remove badges and the space around a folder take slow taps too.
        if (hit == null && (state.editing || state.folder != null)) return@awaitEachGesture
        if (hit != null && state.editing) {
            val size = state.geometry.size(hit.first)
            val corner = Offset(size.width / 2, size.height / 2)
            val badge = hit.second - corner + Offset(Style.Space1.toPx(), Style.Space1.toPx())
            val handle = hit.second + corner - Offset(Style.Space1.toPx(), Style.Space1.toPx())
            if ((down.position - badge).getDistance() < Style.RemoveTouch.toPx() / 2) return@awaitEachGesture
            if (hit.first is WidgetItem && (down.position - handle).getDistance() < Style.Grip.toPx() / 2) return@awaitEachGesture
        }
        fun moved(to: Offset) = (to - down.position).getDistance() > viewConfiguration.touchSlop

        val ended = withTimeoutOrNull(if (state.editing) Motion.EDIT_PRESS_MS else Motion.LONG_PRESS_MS) {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.find { it.id == down.id }
                if (change == null || !change.pressed || event.changes.size > 1 || moved(change.position)) break
            }
        }
        if (ended != null) return@awaitEachGesture
        state.longPress(hit, down.position)
        val tracker = VelocityTracker()
        var velocity = Velocity.Zero
        try {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { it.consume() }
                val change = event.changes.find { it.id == down.id } ?: break
                tracker.addPosition(change.uptimeMillis, change.position)
                if (!change.pressed) {
                    velocity = tracker.calculateVelocity()
                    break
                }
                if (state.dragged == null && hit != null && moved(change.position)) state.pickUp(hit.first, down.position, hit.second)
                state.dragTo(change.position)
            }
        } finally {
            state.drop(velocity)
        }
    }
}

@Composable
private fun Wallpaper(state: HomeState) {
    val zoom = Modifier.fillMaxSize().graphicsLayer {
        val scale = 1 + Motion.WALLPAPER_ZOOM * state.away.value.coerceAtLeast(0f)
        scaleX = scale
        scaleY = scale
    }
    val image = state.wallpaper?.image
    if (image != null) Image(image, null, zoom, contentScale = ContentScale.Crop)
    else Canvas(zoom) {
        drawRect(Brush.verticalGradient(Style.theme.sky))
        fun light(color: Color, x: Float, y: Float, r: Float) = drawRect(
            Brush.radialGradient(listOf(color.copy(alpha = color.alpha * Style.theme.glow), color.copy(alpha = 0f)), Offset(size.width * x, size.height * y), size.height * r),
        )
        light(Style.Lights[0], .1f, .12f, .38f)
        light(Style.Lights[1], .95f, .5f, .36f)
        light(Style.Lights[2], .2f, .95f, .4f)
        light(Style.Lights[3], .85f, .05f, .26f)
    }
}

/**
 * Up brings every app, following the finger; down opens the phone's notification panel. A swipe that starts on a widget
 * with a list in it scrolls the list.
 */
private fun Modifier.verticalSwipe(state: HomeState) = pointerInput(state) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val widget = state.itemAt(down.position)?.first as? WidgetItem
        if (state.editing || widget != null && state.widgets.scrolls(widget.widget)) return@awaitEachGesture
        val range = state.geometry.height * .35f
        var pulled = 0f
        val start = awaitVerticalTouchSlopOrCancellation(down.id) { change, over -> change.consume(); pulled = -over } ?: return@awaitEachGesture
        if (pulled < 0) return@awaitEachGesture state.openNotifications()
        val tracker = VelocityTracker()
        tracker.addPosition(start.uptimeMillis, start.position)
        verticalDrag(start.id) {
            tracker.addPosition(it.uptimeMillis, it.position)
            pulled -= it.positionChange().y
            it.consume()
            state.pullSearch((pulled / range).coerceIn(0f, 1f))
        }
        // Decide by where the pull would coast to, at UIScrollView's normal deceleration of 0.998 per ms.
        val velocity = -tracker.calculateVelocity().y
        state.settleSearch((pulled + velocity * .499f) / range > .5f, velocity / range)
    }
}

@Composable
private fun Pages(state: HomeState, geometry: Geometry, backdrop: Backdrop) {
    val band = remember(geometry) { RubberBand { geometry.width } }
    HorizontalPager(
        state.pager,
        Modifier
            .fillMaxSize()
            .verticalSwipe(state)
            .nestedScroll(band)
            .graphicsLayer { translationX = band.offset },
        beyondViewportPageCount = state.layout().pages.size, // building a page takes several frames, too long for a swipe
        overscrollEffect = null,
        flingBehavior = PagerDefaults.flingBehavior(state.pager, snapAnimationSpec = Motion.smooth()),
    ) { page ->
        val home = LocalJiggle.current
        val jiggle = remember(home, page) {
            home?.let { Jiggle(derivedStateOf { if (page == state.pager.currentPage || state.pager.isScrollInProgress) it.clock.value else 0f }, it.amount) }
        }
        CompositionLocalProvider(LocalJiggle provides jiggle) { Box(Modifier.fillMaxSize()) {
            val items = state.layout().pages.getOrNull(page).orEmpty()
            items.zip(geometry.centers(items)) { item, center ->
                key(item.id) { Placed(state, item, center, backdrop, label = true) }
            }
        } }
    }
}

@Composable
private fun Dock(state: HomeState, geometry: Geometry, backdrop: Backdrop) {
    val density = LocalDensity.current
    Box(
        Modifier
            .offset(y = with(density) { geometry.dockTop.toDp() })
            .padding(horizontal = Style.Edge)
            .size(with(density) { geometry.width.toDp() } - Style.Edge * 2, with(density) { geometry.dockHeight.toDp() })
            .glass(backdrop, Style.PanelShape, clear = true, parentScale = { 1 - Motion.HOME_SHRINK * state.away.value }),
    )
    val dock = state.layout().dock
    dock.forEachIndexed { index, item ->
        key(item.id) { Placed(state, item, geometry.dockCell(index, dock.size), backdrop, label = false) }
    }
}

/** An icon centered on [center]. It glides when its place changes, and hides while its double is being carried. */
@Composable
fun Placed(state: HomeState, item: Item, center: Offset, backdrop: Backdrop, label: Boolean, removable: Boolean = true) {
    val at by animateOffsetAsState(center, Motion.snappy())
    val size = with(LocalDensity.current) { state.geometry.size(item).toDpSize() }
    Box(
        Modifier
            .offset { at.round() }
            .offset(-size.width / 2, -size.height / 2)
            .graphicsLayer {
                val open = state.folder == item.id && state.folderCovers
                alpha = when {
                    state.dragged?.id != item.id && !open -> 1f
                    item is WidgetItem -> .01f // at 0 it would not be drawn, and the carried copy is a copy of that drawing
                    else -> 0f
                }
            },
    ) {
        if (item is WidgetItem) return@Box Widget(state, item, size, backdrop)
        Icon(
            state, item, size.width, backdrop, label = label,
            onClick = {
                when {
                    item is FolderItem -> state.openFolder(item.id)
                    !state.editing -> state.apps[item.id]?.let { state.launch(it, center) }
                }
            },
            onMenu = { state.openMenu(item, center) },
            onRemove = if (removable && state.editing) ({ state.remove(item) }) else null,
        )
    }
}

@Composable
fun Icon(
    state: HomeState, item: Item, size: Dp, backdrop: Backdrop,
    label: Boolean, onClick: () -> Unit, onMenu: () -> Unit = {}, hold: Boolean = false, onRemove: (() -> Unit)? = null,
) {
    val name = (item as? FolderItem)?.name ?: state.apps[item.id]?.label ?: return
    var pressed by remember { mutableStateOf(false) }
    val press by animateFloatAsState(if (pressed) 1f else 0f, if (pressed) Motion.interactive() else Motion.bouncy())
    val isTarget by remember(item.id) { derivedStateOf { state.mergeTarget == item.id } }
    val target by animateFloatAsState(if (isTarget) 1f else 0f, Motion.bouncy())
    val merging by remember { derivedStateOf { target > 0f } }
    val jiggle = LocalJiggle.current

    Box(
        Modifier
            .size(size)
            .graphicsLayer {
                val scale = 1 - Motion.PRESS_SHRINK * press + .12f * target
                scaleX = scale
                scaleY = scale
                if (jiggle != null) wiggle(jiggle, item, Motion.ICON_WIGGLE)
            },
    ) {
        Box(
            Modifier
                .size(size)
                .pointerInput(Unit) {
                    // Answers on touch down. The usual pressed state waits to see whether the finger is scrolling.
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        pressed = true
                        try {
                            do {
                                val change = awaitPointerEvent().changes.find { it.id == down.id }
                            } while (change != null && change.pressed && !change.isConsumed && (change.position - down.position).getDistance() < viewConfiguration.touchSlop)
                        } finally {
                            pressed = false
                        }
                    }
                }
                .combinedClickable(null, null, role = Role.Button, onLongClick = onMenu.takeIf { hold }, hapticFeedbackEnabled = false, onClick = onClick)
                .semantics {
                    contentDescription = name
                    onLongClick("More options") { onMenu(); true }
                },
        ) {
            if (item is FolderItem) FolderTile(state, item, size, backdrop)
            else {
                // The app under a carried icon shrinks into the folder it is about to become.
                if (merging) Box(Modifier.size(size).glass(backdrop, Style.tileShape(size), clear = true, presence = { target }))
                val icon = state.apps.getValue(item.id).icon
                Canvas(Modifier.size(size).graphicsLayer { val s = 1 - .3f * target; scaleX = s; scaleY = s }) {
                    val dim = if (press > 0f) ColorFilter.tint(Style.Pressed.copy(alpha = Style.Pressed.alpha * press.coerceIn(0f, 1f)), BlendMode.SrcAtop) else null
                    drawImage(icon, dstSize = this.size.toIntSize(), colorFilter = dim)
                }
            }
        }
        if (label) BasicText(
            name,
            Modifier.align(Alignment.BottomCenter).offset(y = Style.Space1).layout { text, _ ->
                // Hangs below the icon, however tall the phone's text size makes it.
                text.measure(Constraints(maxWidth = (size + Style.Edge).roundToPx())).run { layout(width, 0) { place(0, 0) } }
            }.graphicsLayer {}, // a shortened name clips itself, and without its own layer it does so to that height of 0
            style = Style.Label.on(LocalInk.current), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        RemoveBadge(name, onRemove)
    }
}

private fun GraphicsLayerScope.wiggle(jiggle: Jiggle, item: Item, degrees: Float) {
    // Neighbours start at different points, turn opposite ways and keep slightly different time.
    val seed = item.id.hashCode()
    val t = 2 * PI.toFloat() * (jiggle.clock.value * (JIGGLE_BEATS - 1 + (seed ushr 9) % 3) / JIGGLE_BEATS + (seed and 0xFF) / 255f)
    rotationZ = sin(t) * degrees * jiggle.amount.value * if (seed and 0x100 == 0) 1 else -1
    translationY = cos(t) * Motion.WiggleShift.toPx() * jiggle.amount.value
}

/** Pops up on the top left corner while [onRemove] is set. */
@Composable
private fun RemoveBadge(name: String, onRemove: (() -> Unit)?) {
    val badge by animateFloatAsState(if (onRemove != null) 1f else 0f, Motion.bouncy())
    val badged by remember { derivedStateOf { badge > .01f } }
    if (badged) Box(
        Modifier
            .offset(-Style.Space4, -Style.Space4)
            .size(Style.RemoveTouch)
            .graphicsLayer { scaleX = badge; scaleY = badge }
            .clickable(null, null, role = Role.Button) { onRemove?.invoke() }
            .semantics { contentDescription = "Remove $name from Home" },
        Alignment.Center,
    ) {
        Canvas(Modifier.size(Style.Remove)) {
            drawCircle(Style.Badge)
            drawLine(Style.BadgeInk, Offset(size.width * .29f, center.y), Offset(size.width * .71f, center.y), Style.Line.toPx())
        }
    }
}

/** A live widget. While editing it wiggles like the icons, ignores taps and shows a handle to resize it. */
@Composable
private fun Widget(state: HomeState, item: WidgetItem, size: DpSize, backdrop: Backdrop) {
    val own = OwnWidget.of(item.widget)
    val info = remember(item.widget) { state.widgets.info(item.widget) }
    val name = own?.label ?: remember(info) { info?.loadLabel(state.widgets.packages) ?: "Widget" }
    val jiggle = LocalJiggle.current
    val layer = rememberGraphicsLayer()
    DisposableEffect(layer) {
        state.widgetLayers[item.id] = layer
        onDispose { state.widgetLayers.remove(item.id, layer) }
    }
    LaunchedEffect(size) { state.widgets.resized(item.widget, size.width.value, size.height.value) }
    Box(Modifier.size(size).graphicsLayer { if (jiggle != null) wiggle(jiggle, item, Motion.WIDGET_WIGGLE) }) {
        Box(Modifier.size(size).drawWithContent { layer.record { this@drawWithContent.drawContent() }; drawLayer(layer) }) {
            if (own == null) key(Style.dark) { AndroidView({ state.widgets.view(item.widget) }, Modifier.fillMaxSize().clip(Style.PanelShape)) }
            else Box(Modifier.clickable(null, null, role = Role.Button, onClickLabel = "Open") { state.open(own) }) { OwnWidgetFace(own, size, backdrop) }
        }
        if (state.editing) Box(Modifier.size(size).pointerInput(Unit) { detectTapGestures {} }.semantics { contentDescription = name })
        RemoveBadge(name, if (state.editing) ({ state.remove(item) }) else null)
        if (state.editing && (info?.resizeMode ?: 0) != 0) ResizeHandle(state, item, Modifier.align(Alignment.BottomEnd))
    }
}

/** The curved grip iOS puts on the corner of a widget. */
@Composable
private fun ResizeHandle(state: HomeState, item: WidgetItem, modifier: Modifier) {
    val now by rememberUpdatedState(item)
    Canvas(
        modifier.offset(Style.Space3, Style.Space3).size(Style.Grip)
            .pointerInput(Unit) {
                var before = Layout()
                var start = now
                var by = Offset.Zero
                detectDragGestures(onDragStart = { before = state.layout(); start = now; by = Offset.Zero }) { change, move ->
                    change.consume()
                    by += move
                    state.resize(before, start, by)
                }
            }
            .semantics { contentDescription = "Resize widget" },
    ) {
        val arc = Style.GripArc.toPx()
        val end = Style.GripEnd.toPx() - arc
        for ((color, width) in listOf(Style.BadgeInk to Style.GripRim, Style.OnDark to Style.GripLine))
            drawArc(color, 15f, 60f, false, Offset(end, end), Size(arc, arc), style = Stroke(width.toPx(), cap = StrokeCap.Round))
    }
}

/** The widget as last drawn, for the copy that is carried or shown with its menu. */
@Composable
fun WidgetPicture(state: HomeState, item: WidgetItem) {
    val size = with(LocalDensity.current) { state.geometry.size(item).toDpSize() }
    Canvas(Modifier.size(size)) { state.widgetLayers[item.id]?.let { drawLayer(it) } }
}

@Composable
private fun FolderTile(state: HomeState, folder: FolderItem, size: Dp, backdrop: Backdrop) {
    Box(Modifier.size(size).glass(backdrop, Style.tileShape(size), clear = true))
    val icons = folder.apps.take(FOLDER_PAGE).mapNotNull { state.apps[it]?.icon }
    Canvas(Modifier.size(size)) {
        val small = this.size.width * .23f
        val gap = (this.size.width * .8f - small * 3) / 2
        icons.forEachIndexed { i, icon ->
            val x = this.size.width * .1f + i % 3 * (small + gap)
            val y = this.size.width * .1f + i / 3 * (small + gap)
            drawImage(
                icon, dstOffset = Offset(x, y).round(), dstSize = Size(small, small).toIntSize(),
                filterQuality = FilterQuality.High,
            )
        }
    }
}

/** "Search", turning into page dots while pages move; the edit buttons sit beside it. */
@Composable
private fun Pill(state: HomeState, geometry: Geometry, backdrop: Backdrop) {
    val density = LocalDensity.current
    val dots by animateFloatAsState(if (state.pager.isScrollInProgress || state.editing) 1f else 0f, Motion.smooth())
    Row(
        Modifier
            .offset(y = with(density) { geometry.pillTop.toDp() })
            .width(with(density) { geometry.width.toDp() })
            .padding(horizontal = Style.Edge),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val buttons by animateFloatAsState(if (state.editing) 1f else 0f, Motion.bouncy())
        val shown by remember { derivedStateOf { buttons > .01f } }
        val pop = Modifier.graphicsLayer { scaleX = buttons; scaleY = buttons }
        @Composable
        fun EditButton(text: String, onClick: () -> Unit) = Box(Modifier.width(Style.PillWidth), Alignment.Center) {
            if (shown) GlassButton({ if (state.editing) onClick() }, backdrop, pop.size(Style.PillWidth, Style.Pill)) { BasicText(text, style = Style.Button) }
        }
        EditButton("Customize") {
            state.openMenu(null, with(density) { Offset((Style.Edge + Style.PillWidth / 2).toPx(), geometry.pillTop + geometry.pillHeight / 2) })
        }
        GlassButton({ if (!state.editing) state.settleSearch(true, typing = true) }, backdrop, Modifier.size(Style.PillWidth, Style.Pill).semantics { contentDescription = "Search" }) {
            BasicText("Search", Modifier.graphicsLayer { alpha = 1 - dots }, style = Style.Button)
            Canvas(Modifier.size(Style.PillWidth - Style.Edge * 2, Style.Dots).graphicsLayer { alpha = dots }) {
                pageDots(state.pager.pageCount, state.pager.currentPage + state.pager.currentPageOffsetFraction, Style.Ink)
            }
        }
        EditButton("Done", state::doneEditing)
    }
}

@Composable
private fun Carried(state: HomeState, geometry: Geometry, backdrop: Backdrop) {
    val item = state.dragged ?: return
    val size = with(LocalDensity.current) { geometry.icon.toDp() }
    val merge by animateFloatAsState(if (state.mergeTarget != null) 1f else 0f, Motion.bouncy())
    val whole = geometry.size(item)
    Box(
        Modifier
            .offset { (state.dragAt - Offset(whole.width / 2, whole.height / 2)).round() }
            .graphicsLayer {
                val scale = 1 + (if (item is WidgetItem) .04f else .14f) * state.lift.value - .3f * merge
                scaleX = scale
                scaleY = scale
                alpha = 1 - .12f * state.lift.value.coerceIn(0f, 1f)
            },
    ) {
        if (item is WidgetItem) WidgetPicture(state, item)
        else CompositionLocalProvider(LocalJiggle provides null) { Icon(state, item, size, backdrop, label = false, onClick = {}) }
    }
}
