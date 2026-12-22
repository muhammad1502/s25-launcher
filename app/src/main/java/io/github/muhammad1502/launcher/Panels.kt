package io.github.muhammad1502.launcher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
        ?: layout.pages.getOrNull(state.pager.currentPage)?.indexOfFirst { it.id == folder.id }?.takeIf { it >= 0 }?.let(geometry::pageCell)
        ?: Offset(geometry.width / 2, geometry.height / 2)

    Box(Modifier.fillMaxSize().clickable(null, null, onClickLabel = "Close folder") { state.closeFolder() })

    var name by remember(folder.id) { mutableStateOf(folder.name) }
    val focus = LocalFocusManager.current
    BasicTextField(
        name, { name = it; state.rename(folder.id, it) },
        Modifier.offset(y = top - 64.dp).fillMaxWidth().padding(horizontal = 36.dp).graphicsLayer { alpha = progress.value.coerceIn(0f, 1f) }
            .semantics { contentDescription = "Folder name" },
        textStyle = WhiteText.copy(fontSize = 30.sp, textAlign = TextAlign.Center),
        singleLine = true, cursorBrush = SolidColor(Color.White),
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
            alpha = (progress.value * 5).coerceIn(0f, 1f)
        },
    ) {
        // Swallows taps, so only a tap outside the panel closes it.
        Box(
            Modifier.offset(left, top).size(side)
                .glass(backdrop, RoundedCornerShape(38.dp), thickness = 2f, tint = Color.White.copy(alpha = .16f), presence = { progress.value })
                .clickable(null, null) {},
        )
        val pager = rememberPagerState { (folder.apps.size + FOLDER_PAGE - 1) / FOLDER_PAGE }
        LaunchedEffect(pager.currentPage) { state.folderPage = pager.currentPage }
        // As wide as the panel, but laid out in screen coordinates like every other icon.
        HorizontalPager(pager, Modifier.offset(left, top).size(side), overscrollEffect = null) { page ->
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
        if (pager.pageCount > 1) Canvas(Modifier.offset(left, top + side + 14.dp).size(side, 8.dp)) {
            repeat(pager.pageCount) { i ->
                drawCircle(Color.White.copy(alpha = if (i == pager.currentPage) 1f else .4f), 3.5.dp.toPx(), Offset(center.x + (i - (pager.pageCount - 1) / 2f) * 14.dp.toPx(), center.y))
            }
        }
    }
}

/** Pops open from the icon that was held. */
@Composable
fun MenuPanel(state: HomeState, geometry: Geometry, backdrop: Backdrop) {
    val menu = state.menu ?: return
    val density = LocalDensity.current
    val progress = state.menuProgress
    val app = state.apps[menu.item.id]
    val actions = buildList<Pair<String, () -> Unit>> {
        if (app != null) add("App info" to { state.appInfo(app) })
        if (app != null && !state.layout().hasApp(app.key)) add("Add to Home Screen" to { state.addToHome(app) })
        else {
            if (!state.searching) add("Edit Home Screen" to { state.edit() })
            add((if (menu.item is FolderItem) "Remove folder" else "Remove from Home Screen") to { state.remove(menu.item) })
        }
    }
    Box(Modifier.fillMaxSize().clickable(null, null, onClickLabel = "Close menu") { state.closeMenu() })

    val icon = with(density) { geometry.icon.toDp() }
    Box(
        Modifier
            .offset(with(density) { menu.center.x.toDp() } - icon / 2, with(density) { menu.center.y.toDp() } - icon / 2)
            .graphicsLayer { val s = 1 + .1f * progress.value; scaleX = s; scaleY = s },
    ) { Icon(state, menu.item, icon, backdrop, label = false, onClick = { state.closeMenu() }) }

    val width = 250.dp
    val row = 48.dp
    val height = row * actions.size + 12.dp
    val x = with(density) { menu.center.x.toDp() }
    val y = with(density) { menu.center.y.toDp() }
    val screen = with(density) { geometry.width.toDp() }
    val left = (if (x < screen / 2) x - icon / 2 else x + icon / 2 - width).coerceIn(12.dp, screen - width - 12.dp)
    val below = y + icon / 2 + 16.dp + height < with(density) { geometry.dockTop.toDp() }
    Column(
        Modifier
            .offset(left, if (below) y + icon / 2 + 16.dp else y - icon / 2 - 16.dp - height)
            .size(width, height)
            .glass(
                backdrop, RoundedCornerShape(28.dp), thickness = 2f, tint = Color(0xFF1C1C1E).copy(alpha = .45f), presence = { progress.value },
                layer = {
                    val s = lerp(.2f, 1f, progress.value)
                    scaleX = s
                    scaleY = s
                    transformOrigin = TransformOrigin((x - left) / width, if (below) 0f else 1f)
                    alpha = (progress.value * 3).coerceIn(0f, 1f)
                },
            )
            .padding(vertical = 6.dp),
    ) {
        actions.forEach { (text, action) ->
            Box(
                Modifier.fillMaxWidth().height(row).clickable(null, null) { state.closeMenu(); action() }.padding(horizontal = 20.dp),
                Alignment.CenterStart,
            ) { BasicText(text, style = if (text.startsWith("Remove")) WhiteText.copy(color = Color(0xFFFF8A80), fontSize = 16.sp) else WhiteText.copy(fontSize = 16.sp)) }
        }
    }
}

/** Spotlight. With nothing typed it lists every app, including those taken off Home. */
@Composable
fun Search(state: HomeState, backdrop: Backdrop) {
    val progress = state.searchProgress
    val visible by remember { androidx.compose.runtime.derivedStateOf { progress.value > .01f } }
    if (!visible) return
    var query by remember { mutableStateOf("") }
    val apps = state.apps.values.filter { it.label.contains(query.trim(), ignoreCase = true) }
        .sortedByDescending { it.label.startsWith(query.trim(), ignoreCase = true) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    LaunchedEffect(state.searching) {
        if (state.searching) focus.requestFocus() else { focusManager.clearFocus(); keyboard?.hide() }
    }
    val icon = with(LocalDensity.current) { state.geometry.icon.toDp() }
    fun open(app: App, center: Offset) { state.launch(app, center); state.settleSearch(false) }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().graphicsLayer {
            alpha = (progress.value * 1.5f - .5f).coerceIn(0f, 1f)
            translationY = (progress.value - 1) * 60.dp.toPx()
        },
    ) {
        LazyVerticalGrid(
            GridCells.Fixed(COLUMNS), Modifier.weight(1f),
            contentPadding = PaddingValues(14.dp, 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(apps, key = { it.key }) { app ->
                var center by remember { mutableStateOf(Offset.Zero) }
                Box(
                    Modifier.animateItem(placementSpec = Motion.snappy()).height(icon + 22.dp).onGloballyPositioned { center = it.boundsInRoot().topCenter + Offset(0f, state.geometry.icon / 2) }
                        .combinedClickable(null, null, onLongClick = { focusManager.clearFocus(); state.openMenu(AppItem(app.key), center) }) { open(app, center) },
                    Alignment.TopCenter,
                ) { Icon(state, AppItem(app.key), icon, backdrop, label = true, onClick = { open(app, center) }) }
            }
        }
        Row(Modifier.padding(16.dp, 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Box(Modifier.weight(1f).height(48.dp).glass(backdrop, RoundedCornerShape(24.dp), presence = { progress.value }).padding(horizontal = 20.dp), Alignment.CenterStart) {
                if (query.isEmpty()) BasicText("Search", style = WhiteText.copy(fontSize = 17.sp, color = Color.White.copy(alpha = .7f)))
                BasicTextField(
                    query, { query = it }, Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Search apps" },
                    textStyle = WhiteText.copy(fontSize = 17.sp), singleLine = true, cursorBrush = SolidColor(Color.White),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions { apps.firstOrNull()?.let { open(it, Offset(state.geometry.width / 2, state.geometry.height / 2)) } },
                )
            }
            GlassButton({ state.settleSearch(false) }, backdrop, Modifier.size(48.dp).semantics { contentDescription = "Close search" }) {
                Canvas(Modifier.size(14.dp)) {
                    drawLine(Color.White, Offset.Zero, Offset(size.width, size.height), 2.dp.toPx())
                    drawLine(Color.White, Offset(size.width, 0f), Offset(0f, size.height), 2.dp.toPx())
                }
            }
        }
    }
}
