package io.github.muhammad1502.launcher

import org.json.JSONArray
import org.json.JSONObject

const val COLUMNS = 4
const val ROWS = 6
const val PAGE_SIZE = COLUMNS * ROWS
const val DOCK_SIZE = 4

sealed interface Item { val id: String }

/** [id] is the app's component plus its user profile, see [App.key]. */
data class AppItem(override val id: String) : Item
data class FolderItem(override val id: String, val name: String, val apps: List<String>) : Item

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

    /** Inserts at a slot; a full page pushes its last item on to the next page. */
    fun insert(item: Item, page: Int, index: Int): Layout {
        val next = pages.map { it.toMutableList() }.toMutableList()
        var carry: Item? = item
        var p = page
        var at = index
        while (carry != null) {
            if (p == next.size) next += mutableListOf<Item>()
            next[p].add(at.coerceIn(0, minOf(next[p].size, PAGE_SIZE - 1)), carry)
            carry = if (next[p].size > PAGE_SIZE) next[p].removeAt(PAGE_SIZE) else null
            p++
            at = 0
        }
        return copy(pages = next)
    }

    fun insertDock(item: Item, index: Int) =
        if (dock.size >= DOCK_SIZE) this
        else copy(dock = dock.toMutableList().apply { add(index.coerceIn(0, size), item) })

    fun append(item: Item): Layout {
        val page = pages.indexOfLast { it.isNotEmpty() }.coerceAtLeast(0)
        return if (pages[page].size < PAGE_SIZE) insert(item, page, PAGE_SIZE) else insert(item, page + 1, PAGE_SIZE)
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

    /** Drops uninstalled apps and appends newly installed ones, in the order given. */
    fun reconcile(installed: List<String>): Layout {
        if (installed.isEmpty()) return this // the system returned nothing: do not wipe the user's layout
        val present = installed.toSet()
        val gone = (items.flatMap { if (it is FolderItem) it.apps else listOf(it.id) } + known).distinct().filter { it !in present }
        val new = installed.filter { it !in known && !hasApp(it) }.toMutableList()
        val kept = gone.fold(this) { layout, key ->
            // Some apps change icon by swapping their launcher component: the new one takes over the old one's place.
            val heir = new.find { owner(it) == owner(key) } ?: return@fold layout.removeApp(key)
            new -= heir
            layout.replaceApp(key, heir)
        }
        return new.fold(kept) { layout, key -> layout.append(AppItem(key)) }.copy(known = present)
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

        private fun itemJson(item: Item) = JSONObject().put("id", item.id).apply {
            if (item is FolderItem) put("name", item.name).put("apps", JSONArray(item.apps))
        }

        private fun strings(a: JSONArray) = List(a.length()) { a.getString(it) }

        private fun items(a: JSONArray) = List(a.length()) {
            val o = a.getJSONObject(it)
            if (o.has("apps")) FolderItem(o.getString("id"), o.getString("name"), strings(o.getJSONArray("apps")))
            else AppItem(o.getString("id"))
        }
    }
}
