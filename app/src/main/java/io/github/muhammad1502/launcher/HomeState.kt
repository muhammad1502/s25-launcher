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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.roundToInt
import android.annotation.SuppressLint
import android.content.Intent
import android.appwidget.AppWidgetProviderInfo
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.layer.GraphicsLayer
import kotlinx.coroutines.launch
import java.util.UUID

/** Where everything sits, in pixels. Drawing and hit testing both read this, so they cannot disagree. */
class Geometry(val width: Float, val height: Float, top: Float, bottom: Float, val density: Float) {
    private val Dp.px get() = value * density
    val icon = Style.Icon.px
    val side = Style.Edge.px
    val cellWidth = (width - 2 * side) / COLUMNS
    val dockHeight = icon + 2 * Style.Space4.px
    val dockTop = height - bottom - Style.Space2.px - dockHeight
    val pillHeight = Style.Pill.px
    val pillTop = dockTop - Style.Space3.px - pillHeight
    private val gridTop = top + Style.Space4.px
    val cellHeight = (pillTop - Style.Space2.px - gridTop) / ROWS
    val folderSide = width - 2 * Style.Space8.px
    val folderPadding = Style.Space4.px
    val folderTop = (height - folderSide) / 2 - Style.Space5.px
    val folderCell = (folderSide - 2 * folderPadding) / FOLDER_COLUMNS

    /** Widgets line up with the outer edges of the icons around them. */
    fun size(item: Item) = Size(icon + (item.columns - 1) * cellWidth, icon + (item.rows - 1) * cellHeight)

    /** The centers of everything on a page. */
    fun centers(page: List<Item>) = page.zip(page.slots()) { item, at ->
        Offset(side + (at.column + item.columns / 2f) * cellWidth, gridTop + at.row * cellHeight + size(item).height / 2)
    }

    fun slotAt(at: Offset) = Slot(
        ((at.x - side) / cellWidth).toInt().coerceIn(0, COLUMNS - 1),
        ((at.y - gridTop) / cellHeight).toInt().coerceIn(0, ROWS - 1),
    )

    /** How many icons wide and high a widget wants to be. */
    fun span(info: AppWidgetProviderInfo): Pair<Int, Int> {
        fun cells(target: Int, min: Int, cell: Float) = if (target > 0) target else ceil((min + cell - icon) / cell).toInt()
        return cells(info.targetCellWidth, info.minWidth, cellWidth).coerceIn(1, COLUMNS) to
            cells(info.targetCellHeight, info.minHeight, cellHeight).coerceIn(1, ROWS)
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

/** The menu of [item], or of Home itself when there is none. */
class Menu(val item: Item?, val center: Offset, val shortcuts: List<Shortcut>)

/** What a carried icon would do if it stayed where it is. */
sealed interface Hover {
    data class Page(val index: Int, val slot: Slot) : Hover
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
    val widgets: Widgets,
    val layout: () -> Layout,
    private val setLayout: (Layout) -> Unit,
) {
    private val context: Context get() = view.context
    private val launcherApps = context.getSystemService(LauncherApps::class.java)

    var apps by mutableStateOf(emptyMap<String, App>())
    var wallpaper by mutableStateOf<Picture?>(null)
    lateinit var geometry: Geometry

    var editing by mutableStateOf(false)
        private set
    var menu by mutableStateOf<Menu?>(null)
        private set
    var folder by mutableStateOf<String?>(null)
        private set
    var searching by mutableStateOf(false)
        private set
    var typing = false
        private set
    var ownIcons by mutableStateOf(true)
    /** The icon pack in use, by package, and all there are. */
    var pack by mutableStateOf<String?>(null)
    var packs by mutableStateOf(emptyMap<String, String>())
    var picking by mutableStateOf(false)
        private set
    var folderPage = 0
    /** The last drawn picture of each widget, for the copy that is carried or shown with its menu. */
    val widgetLayers = mutableMapOf<String, GraphicsLayer>()

    val menuProgress = Animatable(0f)
    val folderProgress = Animatable(0f)
    /** The panel covers the folder's icon. Until then the icon shows, so there is always one of the two to see. */
    val folderCovers by derivedStateOf { folderProgress.value > Motion.FOLDER_FADE }
    val searchProgress = Animatable(0f)
    val pickProgress = Animatable(0f)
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
    private var opening: Job? = null
    /** From the finger to the icon's center, so the icon stays where it was grabbed. */
    private var grab = Offset.Zero
    /** The layout when the carry began. Each hover starts from it, so pages only passed through end up unchanged. */
    private var base = Layout()
    /** The cell last acted on. Large widgets rearrange what is under the finger, which must not count as a new hover. */
    private var lastSlot: Slot? = null

    // ---- opening and closing things ----

    fun openMenu(item: Item?, center: Offset) {
        if (item != null) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        val app = item?.let { apps[it.id] }
        opening = scope.launch {
            val shortcuts = if (app == null) emptyList() else withContext(Dispatchers.IO) { loadShortcuts(context, app) }
            menu = Menu(item, center, shortcuts)
            menuProgress.animateTo(1f, Motion.open())
        }
    }

    fun open(widget: OwnWidget) {
        runCatching { context.startActivity(Intent(widget.open).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } // no app for it: nothing to open
    }

    fun openShortcut(shortcut: Shortcut) {
        try {
            launcherApps.startShortcut(shortcut.info, null, null)
        } catch (e: RuntimeException) { // removed by its app a moment ago
            Toast.makeText(context, "Can't open ${shortcut.label}", Toast.LENGTH_SHORT).show()
        }
    }

    fun settlePicker(open: Boolean) {
        picking = open
        scope.launch { pickProgress.animateTo(if (open) 1f else 0f, if (open) Motion.open() else Motion.close()) }
    }

    /** Pulls the phone's own notification panel down. Not a public API, but the one other launchers use as well. */
    @SuppressLint("WrongConstant", "PrivateApi")
    fun openNotifications() {
        runCatching { Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(context.getSystemService("statusbar")) }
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

    /** [typing] brings the keyboard up at once. A swipe does not, so it shows a full screen of apps. */
    fun settleSearch(open: Boolean, velocity: Float = 0f, typing: Boolean = false) {
        searching = open
        this.typing = open && typing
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
            picking -> settlePicker(false)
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
                away.animateTo(1f, Motion.leave())
                delay(Motion.NOTHING_OPENED_MS)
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

    fun addWidget(id: Int, info: AppWidgetProviderInfo) {
        val (w, h) = geometry.span(info)
        addWidget(WidgetItem(id, w, h))
    }

    fun addWidget(widget: WidgetItem) {
        setLayout(layout().addWidget(widget, pager.currentPage))
        settlePicker(false)
        val page = layout().pages.indexOfFirst { widget in it }
        scope.launch { pager.animateScrollToPage(page, animationSpec = Motion.smooth()) }
    }

    /** Makes [widget], as it was when the drag began in [before], as large as the finger asks. */
    fun resize(before: Layout, widget: WidgetItem, by: Offset) {
        val mode = widgets.info(widget.widget)?.resizeMode ?: return
        val w = if (mode and AppWidgetProviderInfo.RESIZE_HORIZONTAL != 0) (widget.w + (by.x / geometry.cellWidth).roundToInt()).coerceIn(1, COLUMNS) else widget.w
        val h = if (mode and AppWidgetProviderInfo.RESIZE_VERTICAL != 0) (widget.h + (by.y / geometry.cellHeight).roundToInt()).coerceIn(1, ROWS) else widget.h
        val next = before.resize(widget.copy(w = w, h = h))
        if (next == layout()) return
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        setLayout(next)
    }

    fun addToHome(app: App) = setLayout(layout().append(AppItem(app.key)))

    fun rename(id: String, name: String) = setLayout(layout().updateFolder(id) { it.copy(name = name) })

    // ---- carrying an icon ----

    private val folderOpen get() = folder != null && folderProgress.targetValue == 1f

    val canCarry get() = menu == null && !picking && !searching && searchProgress.value == 0f

    fun itemAt(at: Offset): Pair<Item, Offset>? {
        val slots: List<Pair<Item, Offset>> = when {
            folderOpen -> layout().folder(folder)?.apps.orEmpty().drop(folderPage * FOLDER_PAGE).take(FOLDER_PAGE)
                .mapIndexed { i, key -> AppItem(key) to geometry.folderCell(i) }
            at.y >= geometry.dockTop -> layout().dock.let { d -> d.mapIndexed { i, item -> item to geometry.dockCell(i, d.size) } }
            else -> layout().pages.getOrNull(pager.currentPage).orEmpty().let { it.zip(geometry.centers(it)) }
        }
        val reach = geometry.icon * .62f
        return slots.find { (item, c) ->
            val x = (geometry.size(item).width - geometry.icon) / 2 + reach
            val y = (geometry.size(item).height - geometry.icon) / 2 + reach
            at.x in c.x - x..c.x + x && at.y in c.y - y..c.y + y + reach * .4f
        }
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
        opening?.cancel()
        if (menu != null) closeMenu()
        haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
        editing = true
        dragged = item
        grab = center - at
        dragAt = center
        base = layout()
        lastSlot = null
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
        // A widget goes where its top left cell is, not where the finger holds it.
        val slot = g.slotAt(if (item is WidgetItem) dragAt - Offset((item.w - 1) * g.cellWidth, (item.h - 1) * g.cellHeight) / 2f else at)
        if (item is WidgetItem && (inDock || slot == lastSlot)) return null
        val index = if (inDock) list.indices.minByOrNull { kotlin.math.abs(g.dockCell(it, list.size).x - at.x) } ?: 0
        else list.zip(list.slots()).indexOfFirst { (other, first) -> slot in other.cells(first) }.takeIf { it >= 0 } ?: list.size
        val there = list.getOrNull(index)
        if (there?.id == item.id) return null
        val center = if (inDock) g.dockCell(index, list.size) else g.centers(list).getOrElse(index) { at }
        if (there != null && there !is WidgetItem && item is AppItem && (at - center).getDistance() < g.icon * .5f) return Hover.Merge(there.id)
        if (inDock) return if (list.any { it.id == item.id } || list.size < DOCK_SIZE) Hover.Dock(index + if (there != null && at.x > center.x && list.none { it.id == item.id }) 1 else 0) else null
        // Past the last icon there is only "at the end"; already being there is nothing to do.
        if (there == null && list.lastOrNull()?.id == item.id) return null
        return Hover.Page(index, slot)
    }

    /** How long a hover must hold before it happens. */
    fun dwell(hover: Hover) = when (hover) {
        is Hover.Merge -> Motion.MERGE_MS
        is Hover.Turn -> Motion.TURN_PAGE_MS
        Hover.LeaveFolder -> Motion.LEAVE_FOLDER_MS
        else -> Motion.REARRANGE_MS
    }

    /** [base], but never with fewer pages than are showing. */
    private fun carryBase() = base.copy(pages = base.pages + List((layout().pages.size - base.pages.size).coerceAtLeast(0)) { emptyList() })

    fun applyHover(target: Hover) {
        val item = dragged ?: return
        val current = carryBase()
        val page = pager.currentPage
        when (target) {
            is Hover.Merge -> { mergeTarget = target.id; haptics.performHapticFeedback(HapticFeedbackType.SegmentTick); return }
            is Hover.Page -> { lastSlot = target.slot; setLayout(current.removeApp(item.id).insert(item, page, target.index)) }
            is Hover.Dock -> setLayout(current.removeApp(item.id).insertDock(item, target.index))
            is Hover.Turn -> {
                lastSlot = null
                setLayout(current.removeApp(item.id).insert(item, page + target.by, Int.MAX_VALUE))
                scope.launch { pager.animateScrollToPage(page + target.by, animationSpec = Motion.smooth()) }
            }
            Hover.LeaveFolder -> { closeFolder(); setLayout(current.removeApp(item.id).insert(item, page, Int.MAX_VALUE)) }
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
            ?: current.pages.getOrNull(pager.targetPage)?.let { page -> page.slot()?.let { g.centers(page)[it] } }
    }
}
