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
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.absoluteValue
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

val WhiteText = TextStyle(color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
private val LabelText = TextStyle(
    color = Color.White, fontSize = 12.sp, textAlign = TextAlign.Center,
    shadow = Shadow(Color.Black.copy(alpha = .45f), Offset(0f, 1f), 5f),
)

/** 0..1 around one wiggle while editing, null otherwise. */
private val LocalJiggle = compositionLocalOf<State<Float>?> { null }

@Composable
fun HomeScreen(state: HomeState, pickWallpaper: () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
    val density = LocalDensity.current
    val top = WindowInsets.statusBars.getTop(density).toFloat()
    val bottom = WindowInsets.navigationBars.getBottom(density).toFloat()
    val geometry = remember(constraints, top, bottom, density) {
        Geometry(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat(), top, bottom, density.density)
    }
    state.geometry = geometry

    val wallpaperLayer = rememberLayerBackdrop()
    val homeLayer = rememberLayerBackdrop()
    val jiggle = if (state.editing) {
        rememberInfiniteTransition().animateFloat(0f, 1f, InfiniteRepeatableSpec(tween(Motion.JIGGLE_MS, easing = LinearEasing)))
    } else null

    state.hover?.let { hover ->
        LaunchedEffect(hover, state.hoverTick) {
            delay(state.dwell(hover))
            state.applyHover(hover)
        }
    }

    CompositionLocalProvider(LocalLight provides rememberTiltLight(), LocalJiggle provides jiggle) {
        Box(Modifier.fillMaxSize().carryGesture(state)) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val radius = 28.dp.toPx() * state.depth()
                        renderEffect = if (radius > .5f) BlurEffect(radius, radius) else null
                    }
                    .layerBackdrop(homeLayer),
            ) {
                Box(Modifier.fillMaxSize().layerBackdrop(wallpaperLayer)) { Wallpaper(state) }
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        val scale = 1 - .1f * state.away.value - .08f * max(state.folderProgress.value, state.searchProgress.value)
                        scaleX = scale
                        scaleY = scale
                        translationY = state.searchProgress.value * 48.dp.toPx()
                        alpha = 1 - .5f * state.away.value.coerceIn(0f, 1f)
                    },
                ) {
                    Pages(state, geometry, wallpaperLayer)
                    Pill(state, geometry, wallpaperLayer, pickWallpaper)
                    Dock(state, geometry, wallpaperLayer)
                }
            }
            Canvas(Modifier.fillMaxSize()) { drawRect(Color.Black, alpha = .28f * state.depth()) }
            FolderPanel(state, geometry, homeLayer)
            Search(state, homeLayer)
            MenuPanel(state, geometry, homeLayer)
            Carried(state, geometry, homeLayer)
        }
    }
}

/** How far Home has sunk behind whatever is open on top of it. */
private fun HomeState.depth() = maxOf(menuProgress.value, folderProgress.value, searchProgress.value).coerceIn(0f, 1f)

/**
 * Long press, then carry. Lives above everything and watches first, so a carry survives its icon moving to another page,
 * the dock or out of a folder, and nothing below scrolls or clicks meanwhile.
 */
private fun Modifier.carryGesture(state: HomeState) = pointerInput(state) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (!state.canCarry) return@awaitEachGesture
        val ended = withTimeoutOrNull(if (state.editing) 150 else Motion.LONG_PRESS_MS) {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.find { it.id == down.id }
                if (change == null || !change.pressed || event.changes.size > 1 ||
                    (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                ) break
            }
        }
        if (ended != null) return@awaitEachGesture
        val hit = state.itemAt(down.position)?.first
        state.longPress(down.position)
        try {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { it.consume() }
                val change = event.changes.find { it.id == down.id } ?: break
                if (!change.pressed) break
                if (state.dragged == null && hit != null && (change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                    state.pickUp(hit, change.position)
                }
                state.dragTo(change.position)
            }
        } finally {
            state.drop()
        }
    }
}

@Composable
private fun Wallpaper(state: HomeState) {
    val zoom = Modifier.fillMaxSize().graphicsLayer {
        val scale = 1 + .08f * max(state.depth(), state.away.value)
        scaleX = scale
        scaleY = scale
    }
    val image = state.wallpaper
    if (image != null) Image(image, null, zoom, contentScale = ContentScale.Crop)
    else Canvas(zoom) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFF14285E), Color(0xFF3B2C85), Color(0xFFB0467F), Color(0xFFF08A5D))))
        fun light(color: Long, x: Float, y: Float, r: Float) = drawRect(
            Brush.radialGradient(listOf(Color(color), Color(color).copy(alpha = 0f)), Offset(size.width * x, size.height * y), size.height * r),
        )
        light(0xCC2F9BFF, .1f, .12f, .38f)
        light(0xB3FF5FA8, .95f, .5f, .36f)
        light(0xA6FFC46B, .2f, .95f, .4f)
        light(0x9954E0D0, .85f, .05f, .26f)
    }
}

@Composable
private fun Pages(state: HomeState, geometry: Geometry, backdrop: Backdrop) {
    val band = remember(geometry) { RubberBand { geometry.width } }
    val pulled = remember { mutableFloatStateOf(0f) }
    HorizontalPager(
        state.pager,
        Modifier
            .fillMaxSize()
            .draggable(
                rememberDraggableState { pulled.floatValue += it; state.pullSearch((pulled.floatValue / (geometry.height * .35f)).coerceIn(0f, 1f)) },
                Orientation.Vertical,
                enabled = !state.editing,
                onDragStarted = { pulled.floatValue = 0f },
                onDragStopped = { velocity -> state.settleSearch(velocity > 1200 || velocity > -300 && state.searchProgress.value > .35f, velocity / geometry.height) },
            )
            .nestedScroll(band)
            .graphicsLayer { translationX = band.offset },
        beyondViewportPageCount = 1,
        overscrollEffect = null,
        flingBehavior = PagerDefaults.flingBehavior(state.pager, snapAnimationSpec = Motion.smooth()),
    ) { page ->
        Box(Modifier.fillMaxSize()) {
            state.layout().pages.getOrNull(page)?.forEachIndexed { index, item ->
                key(item.id) { Placed(state, item, geometry.pageCell(index), backdrop, label = true) }
            }
        }
    }
}

@Composable
private fun Dock(state: HomeState, geometry: Geometry, backdrop: Backdrop) {
    val density = LocalDensity.current
    Box(
        Modifier
            .offset(y = with(density) { geometry.dockTop.toDp() })
            .padding(horizontal = 12.dp)
            .size(with(density) { geometry.width.toDp() } - 24.dp, with(density) { geometry.dockHeight.toDp() })
            .glass(backdrop, RoundedCornerShape(34.dp), thickness = 1.3f),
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
    val half = with(LocalDensity.current) { state.geometry.icon.toDp() } / 2
    Box(
        Modifier
            .offset { at.round() }
            .offset(-half, -half)
            .graphicsLayer {
                val open = state.folder == item.id && state.folderProgress.value > 0f
                alpha = if (state.dragged?.id == item.id || open) 0f else 1f
            },
    ) {
        Icon(
            state, item, half * 2, backdrop, label = label,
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
    label: Boolean, onClick: () -> Unit, onMenu: () -> Unit = {}, onRemove: (() -> Unit)? = null,
) {
    val name = (item as? FolderItem)?.name ?: state.apps[item.id]?.label ?: return
    val touches = remember { MutableInteractionSource() }
    val pressed by touches.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 1f else 0f, if (pressed) Motion.interactive() else Motion.bouncy())
    val target by animateFloatAsState(if (state.mergeTarget == item.id) 1f else 0f, Motion.bouncy())
    val jiggle = LocalJiggle.current
    val seed = item.id.hashCode()

    Box(
        Modifier
            .size(size)
            .graphicsLayer {
                val scale = 1 - .06f * press + .12f * target
                scaleX = scale
                scaleY = scale
                if (jiggle != null) {
                    // Neighbours start at different points and turn opposite ways, so they never move in step.
                    val t = 2 * PI.toFloat() * (jiggle.value + (seed and 0xFF) / 255f)
                    rotationZ = sin(t) * 1.6f * if (seed and 0x100 == 0) 1 else -1
                    translationY = cos(t) * .5.dp.toPx()
                }
            },
    ) {
        Box(
            Modifier
                .size(size)
                .clickable(touches, null, role = Role.Button, onClick = onClick)
                .semantics {
                    contentDescription = name
                    onLongClick("More options") { onMenu(); true }
                },
        ) {
            if (item is FolderItem) FolderTile(state, item, size, backdrop)
            else {
                // The app under a carried icon shrinks into the folder it is about to become.
                if (target > 0f) Box(Modifier.size(size).glass(backdrop, RoundedCornerShape(size * .24f), presence = { target }))
                val dim = ColorFilter.tint(Color.Black.copy(alpha = .35f * press.coerceIn(0f, 1f)), BlendMode.SrcAtop)
                Image(
                    state.apps.getValue(item.id).icon, null,
                    Modifier.size(size).graphicsLayer { val s = 1 - .3f * target; scaleX = s; scaleY = s },
                    colorFilter = dim,
                )
            }
        }
        if (label) BasicText(
            name,
            Modifier.align(Alignment.BottomCenter).offset(y = 19.dp).requiredSize(size + 18.dp, 16.dp),
            style = LabelText, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        val badge by animateFloatAsState(if (onRemove != null) 1f else 0f, Motion.bouncy())
        if (badge > .01f) Box(
            Modifier
                .offset((-15).dp, (-15).dp)
                .size(40.dp)
                .graphicsLayer { scaleX = badge; scaleY = badge }
                .clickable(null, null, role = Role.Button) { onRemove?.invoke() }
                .semantics { contentDescription = "Remove $name from Home" },
            Alignment.Center,
        ) {
            Canvas(Modifier.size(22.dp)) {
                drawCircle(Color(0xE6D8D8DC))
                drawLine(Color(0xFF2C2C2E), Offset(this.size.width * .29f, center.y), Offset(this.size.width * .71f, center.y), 2.dp.toPx())
            }
        }
    }
}

@Composable
private fun FolderTile(state: HomeState, folder: FolderItem, size: Dp, backdrop: Backdrop) {
    Box(Modifier.size(size).glass(backdrop, RoundedCornerShape(size * .24f), tint = Color.White.copy(alpha = .22f)))
    val icons = folder.apps.take(FOLDER_PAGE).mapNotNull { state.apps[it]?.icon }
    Canvas(Modifier.size(size)) {
        val small = this.size.width * .23f
        val gap = (this.size.width * .8f - small * 3) / 2
        icons.forEachIndexed { i, icon ->
            val x = this.size.width * .1f + i % 3 * (small + gap)
            val y = this.size.width * .1f + i / 3 * (small + gap)
            drawImage(
                icon, dstOffset = Offset(x, y).round(), dstSize = androidx.compose.ui.unit.IntSize(small.toInt(), small.toInt()),
                filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
            )
        }
    }
}

/** "Search", turning into page dots while pages move; the edit buttons sit beside it. */
@Composable
private fun Pill(state: HomeState, geometry: Geometry, backdrop: Backdrop, pickWallpaper: () -> Unit) {
    val density = LocalDensity.current
    val dots by animateFloatAsState(if (state.pager.isScrollInProgress || state.editing) 1f else 0f, Motion.smooth())
    Row(
        Modifier
            .offset(y = with(density) { geometry.pillTop.toDp() })
            .width(with(density) { geometry.width.toDp() })
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val buttons by animateFloatAsState(if (state.editing) 1f else 0f, Motion.bouncy())
        val pop = Modifier.graphicsLayer { scaleX = buttons; scaleY = buttons }
        @Composable
        fun EditButton(text: String, onClick: () -> Unit) = Box(Modifier.width(104.dp), Alignment.Center) {
            if (buttons > .01f) GlassButton({ if (state.editing) onClick() }, backdrop, pop.size(104.dp, 32.dp)) { BasicText(text, style = WhiteText) }
        }
        EditButton("Wallpaper", pickWallpaper)
        GlassButton({ if (!state.editing) state.settleSearch(true) }, backdrop, Modifier.size(92.dp, 32.dp).semantics { contentDescription = "Search" }) {
            BasicText("Search", Modifier.graphicsLayer { alpha = 1 - dots }, style = WhiteText.copy(fontSize = 13.sp))
            Canvas(Modifier.size(76.dp, 8.dp).graphicsLayer { alpha = dots }) {
                val count = state.pager.pageCount
                val step = minOf(14.dp.toPx(), size.width / count)
                val here = state.pager.currentPage + state.pager.currentPageOffsetFraction
                repeat(count) { i ->
                    val near = (1 - (i - here).absoluteValue).coerceIn(0f, 1f)
                    drawCircle(Color.White.copy(alpha = .4f + .6f * near), step * (.22f + .05f * near), Offset(center.x + (i - (count - 1) / 2f) * step, center.y))
                }
            }
        }
        EditButton("Done", state::doneEditing)
    }
}

@Composable
private fun Carried(state: HomeState, geometry: Geometry, backdrop: Backdrop) {
    val item = state.dragged ?: return
    val size = with(LocalDensity.current) { geometry.icon.toDp() }
    Box(
        Modifier
            .offset { (state.dragAt - Offset(geometry.icon / 2, geometry.icon / 2)).round() }
            .graphicsLayer {
                val scale = 1 + .14f * state.lift.value - if (state.mergeTarget != null) .3f else 0f
                scaleX = scale
                scaleY = scale
                alpha = 1 - .12f * state.lift.value.coerceIn(0f, 1f)
            },
    ) {
        CompositionLocalProvider(LocalJiggle provides null) { Icon(state, item, size, backdrop, label = false, onClick = {}) }
    }
}
