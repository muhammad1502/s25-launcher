package app.lawnchair.s25

import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.pm.LauncherApps
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Process
import app.lawnchair.backup.LawnchairBackup
import app.lawnchair.preferences.PreferenceManager
import app.lawnchair.util.restartLauncher
import com.android.launcher3.LauncherSettings.Favorites
import com.android.launcher3.model.DatabaseHelper
import com.android.launcher3.model.data.AppInfo
import com.android.launcher3.model.data.LauncherAppWidgetInfo
import com.android.launcher3.pm.UserCache
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** One thing on Home. Exactly one of [app], [apps] and [provider] is set; apps are written as component#profile. */
data class LayoutItem(val app: String? = null, val name: String? = null, val apps: List<String>? = null, val provider: String? = null, val w: Int = 1, val h: Int = 1)

data class PlacedItem(val item: LayoutItem, val column: Int, val row: Int)

/** A layout someone wrote, in the format the README describes. */
class S25Layout(val pages: List<List<PlacedItem>>, val dock: List<LayoutItem>) {
    companion object {
        const val COLUMNS = 4
        const val ROWS = 6
        const val DOCK = 4

        /** Throws, with a reason a person can read, when Home could not show the layout as it is written. */
        fun parse(text: String, installed: (String) -> Boolean): S25Layout {
            val json = JSONObject(text)
            val pages = json.getJSONArray("pages").let { a -> List(a.length()) { items(a.getJSONArray(it)) } }
            val dock = items(json.getJSONArray("dock"))
            val apps = (pages.flatten() + dock).flatMap { it.apps ?: listOfNotNull(it.app) }
            require(apps.size == apps.toSet().size) { "an app is in it twice" }
            require(dock.size <= DOCK && dock.none { it.provider != null }) { "the dock holds $DOCK icons" }
            fun present(items: List<LayoutItem>) = items.mapNotNull { item ->
                when {
                    item.app != null -> item.takeIf { installed(item.app) }
                    item.apps != null -> item.copy(apps = item.apps.filter(installed)).takeIf { it.apps!!.isNotEmpty() }
                    else -> item
                }
            }
            pages.forEach(::place) // a page that is too full is a mistake even when some of its apps are missing
            return S25Layout(pages.map { place(present(it)) }.filter { it.isNotEmpty() }, present(dock))
        }

        /** Each item, in order, takes the first free space it fits in. */
        private fun place(items: List<LayoutItem>): List<PlacedItem> {
            val taken = mutableSetOf<Int>()
            return items.map { item ->
                fun cells(at: Int) = (0 until item.h).flatMap { y -> (0 until item.w).map { x -> at + y * COLUMNS + x } }
                val at = (0 until ROWS * COLUMNS).firstOrNull { at -> at % COLUMNS + item.w <= COLUMNS && at / COLUMNS + item.h <= ROWS && cells(at).none { it in taken } }
                requireNotNull(at) { "a page is too full" }
                taken += cells(at)
                PlacedItem(item, at % COLUMNS, at / COLUMNS)
            }
        }

        private fun items(a: JSONArray) = List(a.length()) { i ->
            val o = a.getJSONObject(i)
            when {
                o.has("provider") -> LayoutItem(provider = o.getString("provider"), w = o.getInt("w").coerceIn(1, COLUMNS), h = o.getInt("h").coerceIn(1, ROWS))
                o.has("apps") -> LayoutItem(name = o.optString("name"), apps = o.getJSONArray("apps").let { apps -> List(apps.length()) { apps.getString(it) } })
                else -> LayoutItem(app = o.getString("id"))
            }
        }
    }
}

/** Puts the layout in [uri] on Home and restarts the launcher. Nothing changes when the file is not a valid layout. */
suspend fun loadLayout(context: Context, uri: Uri) = withContext(Dispatchers.IO) {
    val text = context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
    val users = UserCache.INSTANCE.get(context)
    val launcherApps = context.getSystemService(LauncherApps::class.java)
    val installed = launcherApps.profiles.flatMap { user ->
        launcherApps.getActivityList(null, user).map { "${it.componentName.flattenToString()}#${users.getSerialNumberForUser(user)}" }
    }.toSet()
    val layout = S25Layout.parse(text, installed::contains)

    val me = users.getSerialNumberForUser(Process.myUserHandle())
    val staged = File(context.cacheDir, "layout.db").apply { SQLiteDatabase.deleteDatabase(this) }
    SQLiteDatabase.openOrCreateDatabase(staged, null).use { db ->
        db.version = DatabaseHelper.SCHEMA_VERSION
        Favorites.addTableToDb(db, me, false)
        var last = 0
        fun add(type: Int, container: Int, screen: Int, x: Int, y: Int, more: ContentValues.() -> Unit): Int {
            val row = ContentValues().apply {
                put(Favorites._ID, ++last)
                put(Favorites.ITEM_TYPE, type)
                put(Favorites.CONTAINER, container)
                put(Favorites.SCREEN, screen)
                put(Favorites.CELLX, x)
                put(Favorites.CELLY, y)
                put(Favorites.SPANX, 1)
                put(Favorites.SPANY, 1)
                put(Favorites.PROFILE_ID, me)
                more()
            }
            db.insertOrThrow(Favorites.TABLE_NAME, null, row)
            return last
        }
        fun addApp(key: String, container: Int, screen: Int, x: Int, y: Int, rank: Int = 0) = add(Favorites.ITEM_TYPE_APPLICATION, container, screen, x, y) {
            val component = ComponentName.unflattenFromString(key.substringBeforeLast('#'))
            put(Favorites.INTENT, AppInfo.makeLaunchIntent(component).toUri(0))
            put(Favorites.PROFILE_ID, key.substringAfterLast('#').toLong())
            put(Favorites.RANK, rank)
        }
        fun addItem(item: LayoutItem, container: Int, screen: Int, x: Int, y: Int) {
            when {
                item.app != null -> addApp(item.app, container, screen, x, y)

                item.apps != null -> {
                    val folder = add(Favorites.ITEM_TYPE_FOLDER, container, screen, x, y) { put(Favorites.TITLE, item.name) }
                    item.apps.forEachIndexed { i, app -> addApp(app, folder, 0, i % 3, i / 3, i) }
                }

                else -> add(Favorites.ITEM_TYPE_APPWIDGET, container, screen, x, y) {
                    put(Favorites.APPWIDGET_PROVIDER, item.provider)
                    put(Favorites.APPWIDGET_ID, -1)
                    put(Favorites.SPANX, item.w)
                    put(Favorites.SPANY, item.h)
                    // The launcher then asks Android for the widget, and shows a button when the user has to agree first.
                    put(Favorites.RESTORED, LauncherAppWidgetInfo.FLAG_ID_NOT_VALID)
                }
            }
        }
        layout.pages.forEachIndexed { screen, page -> page.forEach { addItem(it.item, Favorites.CONTAINER_DESKTOP, screen, it.column, it.row) } }
        layout.dock.forEachIndexed { i, item -> addItem(item, Favorites.CONTAINER_HOTSEAT, i, i, 0) }
    }

    val prefs = PreferenceManager.getInstance(context)
    prefs.sp.edit()
        .putInt(prefs.workspaceColumns.key, S25Layout.COLUMNS)
        .putInt(prefs.workspaceRows.key, S25Layout.ROWS)
        .putInt(prefs.hotseatColumns.key, S25Layout.DOCK)
        .commit()
    // The launcher takes this file over when it starts.
    val target = context.getDatabasePath(LawnchairBackup.RESTORED_DB_FILE_NAME)
    target.parentFile?.mkdirs()
    staged.copyTo(target, overwrite = true)
    SQLiteDatabase.deleteDatabase(staged)
    restartLauncher(context)
}
