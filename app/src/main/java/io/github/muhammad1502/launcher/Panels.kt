package io.github.muhammad1502.launcher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.util.lerp
import com.kyant.backdrop.Backdrop

/** The folder opens out of its own icon and closes back into it. */
@Composable
fun FolderPanel(state: HomeState, geometry: Geometry, backdrop: Backdrop) {
    val folder = state.layout().folder(state.folder) ?: return
    val density = LocalDensity.current
    val side = with(density) { geometry.folderSide.toDp() }
    val top = with(density) { geometry.folderTop.toDp() }
    val left = with(density) { ((geometry.width - geometry.folderSide) / 2).toDp() }
    val progress = state.folderProgress
    val layout = state.layout()
    val from = layout.dock.indexOfFirst { it.id == folder.id }.takeIf { it >= 0 }?.let { geometry.dockCell(it, layout.dock.size) }
        ?: layout.pages.getOrNull(state.pager.currentPage)?.let { page ->
            page.indexOfFirst { it.id == folder.id }.takeIf { it >= 0 }?.let { geometry.centers(page)[it] }
        }
        ?: Offset(geometry.width / 2, geometry.height / 2)

    Box(Modifier.fillMaxSize().clickable(null, null, onClickLabel = "Close folder") { state.closeFolder() })

    var name by remember(folder.id) { mutableStateOf(folder.name) }
    val focus = LocalFocusManager.current
    BasicTextField(
        name, { name = it; state.rename(folder.id, it) },
        Modifier.offset(y = top - Style.FolderTitle).fillMaxWidth().padding(horizontal = Style.Space8).graphicsLayer { alpha = progress.value.coerceIn(0f, 1f) }
            .semantics { contentDescription = "Folder name" },
        textStyle = Style.Title.on(LocalInk.current),
        singleLine = true, cursorBrush = SolidColor(Style.Ink),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions { focus.clearFocus() },
    )

    Box(
        Modifier.fillMaxSize().graphicsLayer {
            val scale = lerp(geometry.icon / geometry.folderSide, 1f, progress.value)
            val rest = Offset(geometry.width / 2, geometry.folderTop + geometry.folderSide / 2)
            transformOrigin = TransformOrigin(rest.x / size.width, rest.y / size.height)
            scaleX = scale
            scaleY = scale
            translationX = lerp(from.x - rest.x, 0f, progress.value)
            translationY = lerp(from.y - rest.y, 0f, progress.value)
            alpha = (progress.value / Motion.FOLDER_FADE).coerceIn(0f, 1f)
            compositingStrategy = CompositingStrategy.Offscreen // grows as a picture, see HomeScreen
        },
    ) {
        // Swallows taps, so only a tap outside the panel closes it.
        Box(
            Modifier.offset(left, top).size(side)
                .glass(backdrop, Style.PanelShape, thickness = 2f, presence = { progress.value },
                    parentScale = { lerp(geometry.icon / geometry.folderSide, 1f, progress.value) })
                .clickable(null, null) {},
        )
        val pager = rememberPagerState { (folder.apps.size + FOLDER_PAGE - 1) / FOLDER_PAGE }
        val band = remember { RubberBand { geometry.folderSide } }
        LaunchedEffect(pager.currentPage) { state.folderPage = pager.currentPage }
        // As wide as the panel, but laid out in screen coordinates like every other icon.
        HorizontalPager(
            pager, Modifier.offset(left, top).size(side).nestedScroll(band).graphicsLayer { translationX = band.offset }, overscrollEffect = null,
        ) { page ->
            Box(Modifier.fillMaxSize()) {
                folder.apps.drop(page * FOLDER_PAGE).take(FOLDER_PAGE).forEachIndexed { index, app ->
                    key(app) {
                        val cell = geometry.folderCell(index)
                        Box(Modifier.offset(-left, -top)) {
                            Placed(state, AppItem(app), cell, backdrop, label = true)
                        }
                    }
                }
            }
        }
        val ink = LocalInk.current
        if (pager.pageCount > 1) Canvas(Modifier.offset(left, top + side + Style.Space4).size(side, Style.Dots)) {
            pageDots(pager.pageCount, pager.currentPage + pager.currentPageOffsetFraction, ink)
        }
    }
}

private class Action(val text: String, val icon: ImageBitmap? = null, val destructive: Boolean = false, val run: () -> Unit)

/** Pops open from the icon that was held. */
@Composable
fun MenuPanel(state: HomeState, geometry: Geometry, backdrop: Backdrop, pickWallpaper: (alsoLock: Boolean) -> Unit, pickLayout: () -> Unit) {
    val menu = state.menu ?: return
    val density = LocalDensity.current
    val progress = state.menuProgress
    val app = menu.item?.let { state.apps[it.id] }
    val actions = buildList {
        val item = menu.item
        if (item == null) {
            add(Action("Add Widget") { state.settlePicker(true) })
            add(Action("Home Wallpaper") { pickWallpaper(false) })
            add(Action("Home and Lock Wallpaper") { pickWallpaper(true) })
            // What is in use is not offered. The menu has room for three packs beside the rest.
            val pack = state.pack?.takeIf { it in state.packs }
            if (pack != null || !state.ownIcons) add(Action("Matching Icons") { state.pack = null; state.ownIcons = true })
            if (pack != null || state.ownIcons) add(Action("Original Icons") { state.pack = null; state.ownIcons = false })
            (state.packs - setOfNotNull(pack)).entries.take(3).forEach { (name, label) -> add(Action("Icons: $label") { state.pack = name }) }
            add(Action("Load Layout") { pickLayout() })
            return@buildList
        }
        menu.shortcuts.forEach { add(Action(it.label, it.icon) { state.openShortcut(it) }) }
        if (app != null) add(Action("App Info") { state.appInfo(app) })
        if (item is WidgetItem && state.widgets.canConfigure(item.widget)) add(Action("Edit Widget") { state.widgets.configure(item.widget) })
        if (app != null && !state.layout().hasApp(app.key)) add(Action("Add to Home Screen") { state.addToHome(app) })
        else {
            if (!state.searching) add(Action("Edit Home Screen") { state.edit() })
            val remove = when (item) {
                is FolderItem -> "Remove Folder"
                is WidgetItem -> "Remove Widget"
                is AppItem -> "Remove from Home Screen"
            }
            add(Action(remove, destructive = true) { state.remove(item) })
        }
    }
    Box(Modifier.fillMaxSize().clickable(null, null, onClickLabel = "Close menu") { state.closeMenu() })

    val icon = with(density) { geometry.icon.toDp() }
    val whole = menu.item?.let { with(density) { geometry.size(it).toDpSize() } } ?: DpSize(Style.PillWidth, Style.Pill)
    if (menu.item != null) Box(
        Modifier
            .offset(with(density) { menu.center.x.toDp() } - whole.width / 2, with(density) { menu.center.y.toDp() } - whole.height / 2)
            .graphicsLayer { val s = lerp(.94f, if (menu.item is WidgetItem) 1.02f else 1.1f, progress.value); scaleX = s; scaleY = s },
    ) {
        if (menu.item is WidgetItem) WidgetPicture(state, menu.item)
        else Icon(state, menu.item, icon, backdrop, label = false, onClick = { state.closeMenu() })
    }

    val width = Style.MenuWidth
    val height = Style.Row * actions.size + Style.Space2 * 2
    val gap = Style.Space4 + whole.height / 2
    val x = with(density) { menu.center.x.toDp() }
    val y = with(density) { menu.center.y.toDp() }
    val screen = with(density) { geometry.width.toDp() }
    val left = (if (x < screen / 2) x - whole.width / 2 else x + whole.width / 2 - width).coerceIn(Style.Edge, screen - width - Style.Edge)
    val below = y + gap + height < with(density) { geometry.dockTop.toDp() }
    // A tall widget leaves room on neither side.
    val top = (if (below) y + gap else y - gap - height).coerceIn(Style.ScreenMargin, with(density) { geometry.height.toDp() } - Style.ScreenMargin - height)
    fun grown() = lerp(.2f, 1f, progress.value)
    Box(Modifier.fillMaxSize().graphicsLayer {
        scaleX = grown()
        scaleY = grown()
        transformOrigin = TransformOrigin(x.toPx() / size.width, (if (below) top else top + height).toPx() / size.height)
        alpha = (progress.value * 3).coerceIn(0f, 1f)
        compositingStrategy = CompositingStrategy.Offscreen // grows as a picture, see HomeScreen
    }) { Column(
        Modifier
            .offset(left, top)
            .size(width, height)
            .glass(backdrop, Style.PanelShape, thickness = 2f, presence = { progress.value }, parentScale = ::grown)
            .padding(vertical = Style.Space2),
    ) {
        actions.forEach { action ->
            Row(
                Modifier.fillMaxWidth().height(Style.Row).clickable(null, null) {
                    if (progress.targetValue == 1f) { state.closeMenu(); action.run() } // not again while it closes
                }.padding(horizontal = Style.Space5),
                Arrangement.spacedBy(Style.Space3), Alignment.CenterVertically,
            ) {
                BasicText(
                    action.text, Modifier.weight(1f), if (action.destructive) Style.Body.copy(color = Style.Destructive) else Style.Body,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (action.icon != null) Image(action.icon, null, Modifier.size(Style.SmallIcon).clip(Style.iconShape(Style.SmallIcon)))
            }
        }
    } }
}

/** Spotlight. With nothing typed it lists every app, including those taken off Home. */
@Composable
fun Search(state: HomeState, backdrop: Backdrop) {
    val progress = state.searchProgress
    val visible by remember { derivedStateOf { progress.value > .01f } }
    var query by remember { mutableStateOf("") }
    val apps = state.apps.values.filter { it.label.contains(query.trim(), ignoreCase = true) }
        .sortedByDescending { it.label.startsWith(query.trim(), ignoreCase = true) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val grid = rememberLazyGridState()
    // Pulled down past the top it closes, like the app list of any Android launcher.
    val near = with(LocalDensity.current) { Motion.PullToClose.toPx() }
    val band = remember { RubberBand(vertical = true, released = { if (it > near) state.settleSearch(false) }) { state.geometry.height } }
    LaunchedEffect(state.searching, visible) {
        if (state.searching && visible && state.typing) focus.requestFocus()
        else if (!state.searching) { focusManager.clearFocus(); keyboard?.hide() }
    }
    LaunchedEffect(visible) { if (!visible) { query = ""; grid.scrollToItem(0) } }
    val icon = with(LocalDensity.current) { state.geometry.icon.toDp() }
    fun open(app: App, center: Offset) { state.launch(app, center); state.settleSearch(false) }

    Column(
        Modifier
            // Kept built but not placed while closed, so the first pull does not stop to build it.
            .layout { content, constraints -> content.measure(constraints).run { layout(width, height) { if (visible) place(0, 0) } } }
            .sheet(state.searching, progress),
    ) {
        LazyVerticalGrid(
            GridCells.Fixed(COLUMNS),
            Modifier.weight(1f).nestedScroll(band).graphicsLayer {
                alpha = (progress.value * 1.5f - .5f).coerceIn(0f, 1f)
                translationY = band.offset
            },
            state = grid, overscrollEffect = null,
            contentPadding = PaddingValues(Style.Edge), verticalArrangement = Arrangement.spacedBy(Style.Space4),
        ) {
            items(apps, key = { it.key }) { app ->
                var center by remember { mutableStateOf(Offset.Zero) }
                val menu = { focusManager.clearFocus(); state.openMenu(AppItem(app.key), center) }
                Box(
                    Modifier.animateItem(placementSpec = Motion.snappy()).height(icon + Style.Space6).onGloballyPositioned { center = it.boundsInRoot().topCenter + Offset(0f, state.geometry.icon / 2) }
                        .combinedClickable(null, null, onLongClick = menu, hapticFeedbackEnabled = false) { open(app, center) },
                    Alignment.TopCenter,
                ) { Icon(state, AppItem(app.key), icon, backdrop, label = true, hold = true, onMenu = menu, onClick = { open(app, center) }) }
            }
        }
        SearchBar(
            query, { query = it }, "Search", backdrop, progress, Modifier.focusRequester(focus),
            onGo = { apps.firstOrNull()?.let { open(it, Offset(state.geometry.width / 2, state.geometry.height / 2)) } },
            onClose = { state.settleSearch(false) },
        )
    }
}

/** A full screen that rises over the blurred Home. */
private fun Modifier.sheet(open: Boolean, progress: Animatable<Float, AnimationVector1D>) = this
    .fillMaxSize()
    .then(if (open) Modifier.pointerInput(Unit) {} else Modifier) // keeps taps from reaching Home below
    .statusBarsPadding().navigationBarsPadding().imePadding()
    .graphicsLayer { translationY = (1 - progress.value) * Motion.SheetRise.toPx() }

@Composable
private fun SearchBar(
    query: String, onQuery: (String) -> Unit, hint: String, backdrop: Backdrop, progress: Animatable<Float, AnimationVector1D>,
    modifier: Modifier = Modifier, onGo: () -> Unit = {}, onClose: () -> Unit,
) = Row(Modifier.padding(Style.Edge, Style.Space2), Arrangement.spacedBy(Style.Space2), Alignment.CenterVertically) {
    Box(Modifier.weight(1f).height(Style.Row).glass(backdrop, Style.PillShape, presence = { progress.value }).padding(horizontal = Style.Space5), Alignment.CenterStart) {
        if (query.isEmpty()) BasicText(hint, Modifier.graphicsLayer { alpha = progress.value.coerceIn(0f, 1f) }, style = Style.Body.copy(color = Style.Quiet))
        BasicTextField(
            query, onQuery, modifier.fillMaxWidth().semantics { contentDescription = hint },
            textStyle = Style.Body, singleLine = true, cursorBrush = SolidColor(Style.Ink),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go), keyboardActions = KeyboardActions { onGo() },
        )
    }
    GlassButton(onClose, backdrop, Modifier.size(Style.Row).semantics { contentDescription = "Close" }, presence = { progress.value }) {
        Canvas(Modifier.size(Style.Cross).graphicsLayer { alpha = progress.value.coerceIn(0f, 1f) }) {
            drawLine(Style.Ink, Offset.Zero, Offset(size.width, size.height), Style.Line.toPx())
            drawLine(Style.Ink, Offset(size.width, 0f), Offset(0f, size.height), Style.Line.toPx())
        }
    }
}

/** Every widget the phone's apps offer, by app. */
@Composable
fun WidgetPicker(state: HomeState, backdrop: Backdrop) {
    val progress = state.pickProgress
    val visible by remember { derivedStateOf { progress.value > .01f } }
    if (!visible) return
    var query by remember { mutableStateOf("") }
    val all by produceState(emptyList<WidgetChoice>()) { value = withContext(Dispatchers.IO) { state.widgets.choices() } }
    val apps = all.filter { it.app.contains(query.trim(), true) || it.label.contains(query.trim(), true) }.groupBy { it.app }
    val ink = LocalInk.current

    Column(Modifier.sheet(state.picking, progress)) {
        LazyVerticalGrid(
            GridCells.Fixed(2), Modifier.weight(1f).graphicsLayer { alpha = (progress.value * 1.5f - .5f).coerceIn(0f, 1f) },
            contentPadding = PaddingValues(Style.Edge), verticalArrangement = Arrangement.spacedBy(Style.Space4), horizontalArrangement = Arrangement.spacedBy(Style.Space4),
        ) {
            // Each of these can be on Home once.
            val own = OwnWidget.entries.filter { it.label.contains(query.trim(), true) && state.layout().item(it.item.id) == null }
            items(own, span = { GridItemSpan(if (it.w > 2) maxLineSpan else 1) }) { widget ->
                val size = with(LocalDensity.current) { state.geometry.size(widget.item).toDpSize() }
                Column(
                    Modifier.clickable(null, null, role = Role.Button) { state.addWidget(widget.item) }, Arrangement.spacedBy(Style.Space2), Alignment.CenterHorizontally,
                ) {
                    OwnWidgetFace(widget, size, backdrop)
                    BasicText(widget.label, style = Style.Label.on(ink))
                }
            }
            apps.forEach { (app, choices) ->
                item(span = { GridItemSpan(maxLineSpan) }) { BasicText(app, style = Style.Button.on(ink)) }
                items(choices) { choice ->
                    val picture by produceState<ImageBitmap?>(null, choice, Style.dark) { value = withContext(Dispatchers.IO) { state.widgets.preview(choice.info) } }
                    val (w, h) = state.geometry.span(choice.info)
                    Column(
                        Modifier.clickable(null, null, role = Role.Button) { state.widgets.add(choice.info) }, Arrangement.spacedBy(Style.Space1), Alignment.CenterHorizontally,
                    ) {
                        Box(Modifier.fillMaxWidth().height(Style.WidgetPreview), Alignment.Center) { picture?.let { Image(it, null, Modifier.fillMaxSize()) } }
                        BasicText(choice.label, style = Style.Label.on(ink), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        BasicText("$w × $h", style = Style.Label.on(ink))
                    }
                }
            }
        }
        SearchBar(query, { query = it }, "Search widgets", backdrop, progress, onClose = { state.settlePicker(false) })
    }
}
