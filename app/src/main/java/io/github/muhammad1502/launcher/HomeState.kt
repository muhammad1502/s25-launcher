package io.github.muhammad1502.launcher

import android.app.ActivityOptions
import android.content.Context
import android.content.pm.LauncherApps
import android.graphics.Rect
import android.view.View
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

/** Where everything sits, in pixels. Drawing and hit testing both read this, so they cannot disagree. */
class Geometry(val width: Float, val height: Float, top: Float, bottom: Float, val density: Float) {
    private fun dp(value: Int) = value * density
    val icon = Style.Icon.value * density
    val side = Style.Edge.value * density
    val cellWidth = (width - 2 * side) / COLUMNS
    val dockHeight = icon + dp(32)
    val dockTop = height - bottom - dp(8) - dockHeight
    val pillHeight = Style.Pill.value * density
    val pillTop = dockTop - dp(12) - pillHeight
    private val gridTop = top + dp(16)
    val cellHeight = (pillTop - dp(8) - gridTop) / ROWS
    val folderSide = width - 2 * dp(32)
    val folderPadding = dp(16)
    val folderTop = (height - folderSide) / 2 - dp(20)
    val folderCell = (folderSide - 2 * folderPadding) / FOLDER_COLUMNS

    fun pageCell(index: Int) = Offset(
        side + (index % COLUMNS + .5f) * cellWidth,
        gridTop + index / COLUMNS * cellHeight + icon / 2,
    )

    fun pageIndex(at: Offset): Int {
        val column = ((at.x - side) / cellWidth).toInt().coerceIn(0, COLUMNS - 1)
        val row = ((at.y - gridTop) / cellHeight).toInt().coerceIn(0, ROWS - 1)
        return row * COLUMNS + column
    }

    fun dockCell(index: Int, count: Int) =
        Offset(width / 2 + (index - (count - 1) / 2f) * cellWidth, dockTop + dockHeight / 2)

    fun folderCell(index: Int) = Offset(
        (width - folderSide) / 2 + folderPadding + (index % FOLDER_COLUMNS + .5f) * folderCell,
        folderTop + folderPadding + index / FOLDER_COLUMNS * folderCell + icon / 2,
    )

    fun inFolder(at: Offset) =
        at.x in (width - folderSide) / 2..(width + folderSide) / 2 && at.y in folderTop..folderTop + folderSide
}

const val FOLDER_COLUMNS = 3
const val FOLDER_PAGE = FOLDER_COLUMNS * FOLDER_COLUMNS

/** The menu of [item], or the wallpaper choices when there is none. */
class Menu(val item: Item?, val center: Offset)

/** What a carried icon would do if it stayed where it is. */
sealed interface Hover {
    data class Page(val index: Int) : Hover
    data class Dock(val index: Int) : Hover
    data class Merge(val id: String) : Hover
    data class Turn(val by: Int) : Hover
    data object LeaveFolder : Hover
}

@Stable
class HomeState(
    private val view: View,
    private val scope: CoroutineScope,
    val pager: PagerState,
    private val haptics: HapticFeedback,
    val layout: () -> Layout,
    private val setLayout: (Layout) -> Unit,
) {
    private val context: Context get() = view.context
    private val launcherApps = context.getSystemService(LauncherApps::class.java)

    var apps by mutableStateOf(emptyMap<String, App>())
    var wallpaper by mutableStateOf<ImageBitmap?>(null)
    lateinit var geometry: Geometry

    var editing by mutableStateOf(false)
        private set
    var menu by mutableStateOf<Menu?>(null)
        private set
    var folder by mutableStateOf<String?>(null)
        private set
    var searching by mutableStateOf(false)
        private set
    var folderPage = 0

    val menuProgress = Animatable(0f)
    val folderProgress = Animatable(0f)
    val searchProgress = Animatable(0f)
    /** 1 while an app covers Home, springs to 0 on the way back. */
    val away = Animatable(1f)

    var dragged by mutableStateOf<Item?>(null)
        private set
    var dragAt by mutableStateOf(Offset.Zero)
        private set
    val lift = Animatable(0f)
    var hover by mutableStateOf<Hover?>(null)
        private set
    /** Counts applied hovers, so a carry held at the screen edge keeps turning pages. */
    var hoverTick by mutableIntStateOf(0)
        private set
    var mergeTarget by mutableStateOf<String?>(null)
        private set
    private var settling: Job? = null
    /** From the finger to the icon's center, so the icon stays where it was grabbed. */
    private var grab = Offset.Zero
    /** The layout when the carry began. Each hover starts from it, so pages only passed through end up unchanged. */
    private var base = Layout()

    // ---- opening and closing things ----

    fun openMenu(item: Item?, center: Offset) {
        if (item != null) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        menu = Menu(item, center)
        scope.launch { menuProgress.animateTo(1f, Motion.open()) }
    }

    fun closeMenu() {
        scope.launch { menuProgress.animateTo(0f, Motion.close()); menu = null }
    }

    fun openFolder(id: String) {
        folder = id
        folderPage = 0
        scope.launch { folderProgress.animateTo(1f, Motion.open()) }
    }

    fun closeFolder() {
        scope.launch { folderProgress.animateTo(0f, Motion.close()); folder = null }
    }

    fun pullSearch(progress: Float) { scope.launch { searchProgress.snapTo(progress) } }

    fun settleSearch(open: Boolean, velocity: Float = 0f) {
        searching = open
        scope.launch { searchProgress.animateTo(if (open) 1f else 0f, if (open) Motion.open() else Motion.close(), velocity) }
    }

    fun edit() {
        if (!editing) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        editing = true
    }

    fun doneEditing() {
        editing = false
        dropEmptyPages()
    }

    /** Removes empty pages and keeps showing the page that was showing. */
    fun dropEmptyPages() {
        val gone = layout().pages.take(pager.currentPage).count { it.isEmpty() }
        val page = pager.currentPage - gone
        setLayout(layout().withoutEmptyPages())
        if (gone > 0) pager.requestScrollToPage(page.coerceIn(0, layout().pages.lastIndex))
    }

    /** Back and Home both peel off the top layer; returns false when there was nothing to close. */
    fun closeTop(): Boolean {
        when {
            menu != null -> closeMenu()
            searching -> settleSearch(false)
            folder != null -> closeFolder()
            editing -> doneEditing()
            else -> return false
        }
        return true
    }

    fun goHome() {
        if (!closeTop()) scope.launch { pager.animateScrollToPage(0, animationSpec = Motion.smooth()) }
    }

    fun left() { scope.launch { away.snapTo(1f) } }
    fun returned() { scope.launch { away.animateTo(0f, Motion.bouncy(Motion.FINE)) } }

    fun launch(app: App, center: Offset) {
        if (away.isRunning && away.targetValue == 1f) return // a second tap while the first app is opening
        val half = geometry.icon / 2
        val from = Rect((center.x - half).toInt(), (center.y - half).toInt(), (center.x + half).toInt(), (center.y + half).toInt())
        val options = ActivityOptions.makeScaleUpAnimation(view, from.left, from.top, from.width(), from.height())
        try {
            launcherApps.startMainActivity(app.info.componentName, app.info.user, from, options.toBundle())
            scope.launch {
                away.animateTo(1f, Motion.apple(.34f, 0f, Motion.FINE)) // the system's own opening animation lasts 336 ms
                delay(500)
                if (view.hasWindowFocus()) returned() // nothing opened
            }
        } catch (e: RuntimeException) { // uninstalled a moment ago, or its profile is locked
            Toast.makeText(context, "Can't open ${app.label}", Toast.LENGTH_SHORT).show()
        }
    }

    fun appInfo(app: App) = launcherApps.startAppDetailsActivity(app.info.componentName, app.info.user, null, null)

    // ---- changing the layout ----

    fun remove(item: Item) {
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        // Taking a folder apart puts its apps back on Home rather than losing them.
        if (item is FolderItem) {
            val now = layout().folder(item.id) ?: return
            setLayout(now.apps.fold(layout().remove(item.id)) { l, key -> l.append(AppItem(key)) })
        } else setLayout(layout().removeApp(item.id))
        if (!editing) dropEmptyPages()
        if (folder != null && layout().folder(folder) == null) closeFolder()
    }

    fun addToHome(app: App) = setLayout(layout().append(AppItem(app.key)))

    fun rename(id: String, name: String) = setLayout(layout().updateFolder(id) { it.copy(name = name) })

    // ---- carrying an icon ----

    private val folderOpen get() = folder != null && folderProgress.targetValue == 1f

    val canCarry get() = menu == null && !searching && searchProgress.value == 0f

    fun itemAt(at: Offset): Pair<Item, Offset>? {
        val slots: List<Pair<Item, Offset>> = when {
            folderOpen -> layout().folder(folder)?.apps.orEmpty().drop(folderPage * FOLDER_PAGE).take(FOLDER_PAGE)
                .mapIndexed { i, key -> AppItem(key) to geometry.folderCell(i) }
            at.y >= geometry.dockTop -> layout().dock.let { d -> d.mapIndexed { i, item -> item to geometry.dockCell(i, d.size) } }
            else -> layout().pages.getOrNull(pager.currentPage).orEmpty().mapIndexed { i, item -> item to geometry.pageCell(i) }
        }
        val reach = geometry.icon * .62f
        return slots.find { (_, c) -> at.x in c.x - reach..c.x + reach && at.y in c.y - reach..c.y + reach * 1.4f }
    }

    fun longPress(hit: Pair<Item, Offset>?, at: Offset) {
        settling?.cancel()
        dragged = null
        when {
            hit == null -> if (!folderOpen) edit()
            editing -> pickUp(hit.first, at, hit.second)
            else -> openMenu(hit.first, hit.second)
        }
    }

    fun pickUp(item: Item, at: Offset, center: Offset) {
        if (menu != null) closeMenu()
        haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
        editing = true
        dragged = item
        grab = center - at
        dragAt = center
        base = layout()
        scope.launch { lift.animateTo(1f, Motion.bouncy()) }
    }

    fun dragTo(at: Offset) {
        val item = dragged ?: return
        dragAt = at + grab
        val next = hoverAt(item, at)
        if (next != hover) { hover = next; mergeTarget = null }
    }

    private fun hoverAt(item: Item, at: Offset): Hover? {
        val g = geometry
        if (folderOpen) return if (g.inFolder(at)) null else Hover.LeaveFolder
        val edge = g.width * .05f
        if (at.x < edge && pager.currentPage > 0) return Hover.Turn(-1)
        if (at.x > g.width - edge && (pager.currentPage < pager.pageCount - 1 || layout().pages.last().any { it.id != item.id })) return Hover.Turn(1)
        val inDock = at.y > g.dockTop
        val list = if (inDock) layout().dock else layout().pages.getOrNull(pager.currentPage).orEmpty()
        val index = if (inDock) list.indices.minByOrNull { kotlin.math.abs(g.dockCell(it, list.size).x - at.x) } ?: 0 else g.pageIndex(at)
        val there = list.getOrNull(index)
        if (there?.id == item.id) return null
        val center = if (inDock) g.dockCell(index, list.size) else g.pageCell(index)
        if (there != null && item is AppItem && (at - center).getDistance() < g.icon * .38f) return Hover.Merge(there.id)
        if (inDock) return if (list.any { it.id == item.id } || list.size < DOCK_SIZE) Hover.Dock(index + if (there != null && at.x > center.x && list.none { it.id == item.id }) 1 else 0) else null
        // Past the last icon there is only "at the end"; already being there is nothing to do.
        if (there == null && list.lastOrNull()?.id == item.id) return null
        return Hover.Page(index)
    }

    /** How long a hover must hold before it happens, so icons do not scatter as the finger passes over. */
    fun dwell(hover: Hover) = when (hover) {
        is Hover.Merge -> 400L
        is Hover.Turn -> 600L
        Hover.LeaveFolder -> 150L
        else -> 120L
    }

    /** [base], but never with fewer pages than are showing. */
    private fun carryBase() = base.copy(pages = base.pages + List((layout().pages.size - base.pages.size).coerceAtLeast(0)) { emptyList() })

    fun applyHover(target: Hover) {
        val item = dragged ?: return
        val current = carryBase()
        val page = pager.currentPage
        when (target) {
            is Hover.Merge -> { mergeTarget = target.id; haptics.performHapticFeedback(HapticFeedbackType.SegmentTick); return }
            is Hover.Page -> setLayout(current.removeApp(item.id).insert(item, page, target.index))
            is Hover.Dock -> setLayout(current.removeApp(item.id).insertDock(item, target.index))
            is Hover.Turn -> {
                setLayout(current.removeApp(item.id).insert(item, page + target.by, PAGE_SIZE))
                scope.launch { pager.animateScrollToPage(page + target.by, animationSpec = Motion.smooth()) }
            }
            Hover.LeaveFolder -> { closeFolder(); setLayout(current.removeApp(item.id).insert(item, page, PAGE_SIZE)) }
        }
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        hover = null
        hoverTick++
    }

    fun drop(velocity: Velocity) {
        val item = dragged ?: return
        val target = mergeTarget
        hover = null
        mergeTarget = null
        if (target != null) {
            val name = categoryName(context, apps[target])
            setLayout(carryBase().removeApp(item.id).merge(item.id, target, "folder-${UUID.randomUUID()}", name))
        }
        val rest = restingPlace(target ?: item.id, item.id)
        settling = scope.launch {
            launch { lift.animateTo(0f, Motion.bouncy()) }
            val limit = 3000 * geometry.density
            val thrown = Offset(velocity.x.coerceIn(-limit, limit), velocity.y.coerceIn(-limit, limit))
            if (rest != null) animate(Offset.VectorConverter, dragAt, rest, thrown, Motion.snappy(Offset(.5f, .5f))) { value, _ -> dragAt = value }
            dragged = null
        }
        haptics.performHapticFeedback(HapticFeedbackType.GestureEnd)
    }

    private fun restingPlace(target: String, id: String): Offset? {
        val g = geometry
        val current = layout()
        if (folderOpen) return current.folder(folder)?.apps?.indexOf(id)?.takeIf { it >= 0 }?.let { g.folderCell(it % FOLDER_PAGE) }
        fun List<Item>.slot() = indexOfFirst { it.id == target || it is FolderItem && id in it.apps }.takeIf { it >= 0 }
        return current.dock.slot()?.let { g.dockCell(it, current.dock.size) }
            ?: current.pages.getOrNull(pager.targetPage)?.slot()?.let(g::pageCell)
    }
}
