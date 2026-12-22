package io.github.muhammad1502.launcher

import org.json.JSONArray
import org.json.JSONObject

const val COLUMNS = 4
const val ROWS = 6
const val DOCK_SIZE = 4

sealed interface Item { val id: String }

/** [id] is the app's component plus its user profile, see [App.key]. */
data class AppItem(override val id: String) : Item
data class FolderItem(override val id: String, val name: String, val apps: List<String>) : Item

/** A widget [w] by [h] icons large. [widget] is Android's id for it. */
data class WidgetItem(val widget: Int, val w: Int, val h: Int) : Item { override val id get() = "widget-$widget" }

val Item.columns get() = (this as? WidgetItem)?.w ?: 1
val Item.rows get() = (this as? WidgetItem)?.h ?: 1

/** The top left cell of an item. */
data class Slot(val column: Int, val row: Int)

/** Lays a page out: each item, in order, takes the first free space it fits in. */
fun List<Item>.slots(): List<Slot> {
    val taken = mutableSetOf<Slot>()
    return map { item ->
        generateSequence(0) { it + 1 }.map { Slot(it % COLUMNS, it / COLUMNS) }.first { at ->
            at.column + item.columns <= COLUMNS && item.cells(at).none { it in taken }
        }.also { taken += item.cells(it) }
    }
}

fun Item.cells(at: Slot) = (0 until rows).flatMap { y -> (0 until columns).map { x -> Slot(at.column + x, at.row + y) } }

fun List<Item>.fits() = zip(slots()).all { (item, at) -> at.row + item.rows <= ROWS }

/** A phone widget a layout file asks for. Android has to hand out its id before it can be a [WidgetItem]. */
data class WantedWidget(val provider: String, val page: Int, val index: Int, val w: Int, val h: Int)

/** What is on Home and where. Every app appears at most once. [known] remembers apps the user removed from Home. */
data class Layout(
    val pages: List<List<Item>> = listOf(emptyList()),
    val dock: List<Item> = emptyList(),
    val known: Set<String> = emptySet(),
) {
    val items get() = dock + pages.flatten()

    fun item(id: String) = items.find { it.id == id }
    fun folder(id: String?) = items.find { it.id == id } as? FolderItem
    fun hasApp(key: String) = items.any { it.id == key || it is FolderItem && key in it.apps }

    private fun mapLists(change: (List<Item>) -> List<Item>) = copy(pages = pages.map(change), dock = change(dock))

    fun remove(id: String) = mapLists { list -> list.filter { it.id != id } }

    /** Inserts at a place in the order; a full page pushes its last items on to the next page. */
    fun insert(item: Item, page: Int, index: Int): Layout {
        val next = pages.map { it.toMutableList() }.toMutableList()
        while (page >= next.size) next += mutableListOf<Item>()
        next[page].add(index.coerceIn(0, next[page].size), item)
        return copy(pages = next).spill(page, item)
    }

    /** Moves items off the end of [page], never [keep], until the rest fits, and the same for the pages after it. */
    private fun spill(page: Int, keep: Item): Layout {
        val next = pages.map { it.toMutableList() }.toMutableList()
        var p = page
        while (p < next.size && !next[p].fits()) {
            if (p == next.lastIndex) next += mutableListOf<Item>()
            while (!next[p].fits()) next[p + 1].add(0, next[p].removeAt(next[p].indexOfLast { it != keep }))
            p++
        }
        return copy(pages = next)
    }

    /** On [page] if there is room, else on the first page with room, else on a new one, so nothing else moves pages. */
    fun addWidget(widget: WidgetItem, page: Int): Layout {
        val at = (listOf(page) + pages.indices).find { (listOf(widget) + pages[it]).fits() } ?: pages.size
        return insert(widget, at, 0)
    }

    fun resize(widget: WidgetItem): Layout {
        val page = pages.indexOfFirst { list -> list.any { it.id == widget.id } }
        if (page < 0) return this
        return copy(pages = pages.map { list -> list.map { if (it.id == widget.id) widget else it } }).spill(page, widget)
    }

    fun insertDock(item: Item, index: Int) =
        if (dock.size >= DOCK_SIZE) this
        else copy(dock = dock.toMutableList().apply { add(index.coerceIn(0, size), item) })

    fun append(item: Item): Layout {
        val page = pages.indexOfLast { it.isNotEmpty() }.coerceAtLeast(0)
        return insert(item, if ((pages[page] + item).fits()) page else page + 1, Int.MAX_VALUE)
    }

    /** Drops app [key] on [targetId]: joins that folder, or makes a new one there from the two apps. */
    fun merge(key: String, targetId: String, newFolderId: String, newName: String): Layout {
        if (key == targetId) return this
        return remove(key).mapLists { list ->
            list.map {
                when {
                    it.id != targetId -> it
                    it is FolderItem -> it.copy(apps = it.apps + key)
                    else -> FolderItem(newFolderId, newName, listOf(it.id, key))
                }
            }
        }
    }

    fun updateFolder(id: String, change: (FolderItem) -> FolderItem) =
        mapLists { list -> list.map { if (it is FolderItem && it.id == id) change(it) else it } }

    /** Removes app [key] from wherever it is, folders included. A folder left empty goes too. */
    fun removeApp(key: String) = remove(key).mapLists { list ->
        list.map { if (it is FolderItem) it.copy(apps = it.apps - key) else it }
            .filter { it !is FolderItem || it.apps.isNotEmpty() }
    }

    private fun replaceApp(key: String, heir: String) = mapLists { list ->
        list.map {
            when {
                it is FolderItem -> it.copy(apps = it.apps.map { app -> if (app == key) heir else app })
                it.id == key -> AppItem(heir)
                else -> it
            }
        }
    }

    fun withoutEmptyPages() = copy(pages = pages.filter { it.isNotEmpty() }.ifEmpty { listOf(emptyList()) })

    /** Drops uninstalled apps and, with [addNew], appends newly installed ones, in the order given. */
    fun reconcile(installed: List<String>, addNew: Boolean = true): Layout {
        if (installed.isEmpty()) return this // the system returned nothing: do not wipe the user's layout
        val present = installed.toSet()
        val gone = (items.flatMap { if (it is FolderItem) it.apps else if (it is AppItem) listOf(it.id) else emptyList() } + known).distinct().filter { it !in present }
        val new = installed.filter { it !in known && !hasApp(it) }.toMutableList()
        val kept = gone.fold(this) { layout, key ->
            // Some apps change icon by swapping their launcher component: the new one takes over the old one's place.
            val heir = new.find { owner(it) == owner(key) } ?: return@fold layout.removeApp(key)
            new -= heir
            layout.replaceApp(key, heir)
        }
        return (if (addNew) new else emptyList()).fold(kept) { layout, key -> layout.append(AppItem(key)) }.copy(known = present)
    }

    /** Package and profile, without the component. */
    private fun owner(key: String) = key.substringBefore('/') + '#' + key.substringAfterLast('#')

    fun toJson(): String = JSONObject()
        .put("pages", JSONArray(pages.map { page -> JSONArray(page.map(::itemJson)) }))
        .put("dock", JSONArray(dock.map(::itemJson)))
        .put("known", JSONArray(known.toList()))
        .toString()

    companion object {
        fun fromJson(text: String): Layout {
            val json = JSONObject(text)
            return Layout(
                pages = json.getJSONArray("pages").let { a -> List(a.length()) { items(a.getJSONArray(it)) } }.ifEmpty { listOf(emptyList()) },
                dock = items(json.getJSONArray("dock")),
                known = strings(json.getJSONArray("known")).toSet(),
            )
        }

        /**
         * Reads a layout someone wrote: the saved format, where an item may also be a phone widget, named by its provider.
         * Throws when it could not be shown as it is, because Home must never start on a broken layout.
         */
        fun fromFile(text: String): Pair<Layout, List<WantedWidget>> {
            val json = JSONObject(text).put("known", JSONArray())
            val pages = json.getJSONArray("pages")
            val wanted = List(pages.length()) { p ->
                val page = pages.getJSONArray(p)
                val found = (0 until page.length()).filter { page.getJSONObject(it).has("provider") }
                found.map { i ->
                    val o = page.getJSONObject(i)
                    WantedWidget(o.getString("provider"), p, i, o.getInt("w").coerceIn(1, COLUMNS), o.getInt("h").coerceIn(1, ROWS))
                }.also { found.reversed().forEach(page::remove) }
            }.flatten()
            val layout = fromJson(json.toString())
            val ids = layout.items.flatMap { if (it is FolderItem) it.apps + it.id else listOf(it.id) }
            require(ids.size == ids.toSet().size) { "something is on Home twice" }
            require(layout.items.none { it is FolderItem && it.apps.isEmpty() }) { "empty folder" }
            require(layout.dock.size <= DOCK_SIZE && layout.dock.none { it is WidgetItem }) { "the dock holds $DOCK_SIZE icons" }
            require(layout.pages.all { it.fits() }) { "a page is too full" }
            return layout to wanted
        }

        private fun itemJson(item: Item) = JSONObject().put("id", item.id).apply {
            if (item is FolderItem) put("name", item.name).put("apps", JSONArray(item.apps))
            if (item is WidgetItem) put("widget", item.widget).put("w", item.w).put("h", item.h)
        }

        private fun strings(a: JSONArray) = List(a.length()) { a.getString(it) }

        private fun items(a: JSONArray) = List(a.length()) {
            val o = a.getJSONObject(it)
            if (o.has("apps")) FolderItem(o.getString("id"), o.getString("name"), strings(o.getJSONArray("apps")))
            else if (o.has("widget")) WidgetItem(o.getInt("widget"), o.getInt("w").coerceIn(1, COLUMNS), o.getInt("h").coerceIn(1, ROWS))
            else AppItem(o.getString("id"))
        }
    }
}
