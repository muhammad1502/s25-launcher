package io.github.muhammad1502.launcher

import android.appwidget.AppWidgetProviderInfo
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.LauncherApps
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

class HomeActivity : ComponentActivity() {
    private val prefs by lazy { getSharedPreferences("home", MODE_PRIVATE) }
    private var layout by mutableStateOf(Layout())
    private val stale = mutableSetOf<String>()
    private val reload = Channel<Unit>(Channel.CONFLATED)
    private var day = LocalDate.now()
    private var home: HomeState? = null
    private val widgets by lazy { Widgets(this, ::widgetDone) }
    /** Widgets of a loaded layout still to be added, one at a time because Android may ask about each.
     * shortcut: forgotten if Android ends the app while it asks, save them if that turns out to happen. */
    private val wanted = ArrayDeque<WantedWidget>()

    private val packages = object : LauncherApps.Callback() {
        override fun onPackageRemoved(name: String, user: UserHandle) = changed(name)
        override fun onPackageAdded(name: String, user: UserHandle) = changed(name)
        override fun onPackageChanged(name: String, user: UserHandle) = changed(name)
        override fun onPackagesAvailable(names: Array<String>, user: UserHandle, replacing: Boolean) = changed(*names)
        override fun onPackagesUnavailable(names: Array<String>, user: UserHandle, replacing: Boolean) = changed(*names)
        private fun changed(vararg names: String) { stale += names; reload.trySend(Unit) }
    }

    private val profiles = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { reload.trySend(Unit) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(clear, clear)
        window.isNavigationBarContrastEnforced = false
        prefs.getString("layout", null)?.let { text ->
            // A home app that crashes on start locks the phone's owner out, so a bad layout is set aside, not fatal.
            runCatching { Layout.fromJson(text) }.onSuccess { layout = it }
                .onFailure { prefs.edit().putString("layout.bad", text).apply() }
        }
        getSystemService(LauncherApps::class.java).registerCallback(packages, Handler(Looper.getMainLooper()))
        registerReceiver(profiles, IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED) // the calendar icon
            addAction(Intent.ACTION_MANAGED_PROFILE_ADDED)
            addAction(Intent.ACTION_MANAGED_PROFILE_REMOVED)
            addAction(Intent.ACTION_MANAGED_PROFILE_AVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
        })

        Style.dark = resources.configuration.isNightModeActive
        widgets.pending = savedInstanceState?.getInt("widget") ?: 0

        setContent {
            val scope = rememberCoroutineScope()
            val view = LocalView.current
            val haptics = LocalHapticFeedback.current
            val pager = rememberPagerState { layout.pages.size }
            val state = remember { HomeState(view, scope, pager, haptics, widgets, { layout }, ::save).also { home = it } }

            LaunchedEffect(Unit) {
                launch { state.wallpaper = withContext(Dispatchers.IO) { loadWallpaper(this@HomeActivity) } }
                state.ownIcons = prefs.getBoolean("ownIcons", true)
                state.pack = prefs.getString("pack", null)
                launch {
                    snapshotFlow { state.ownIcons to state.pack }.collect { (own, pack) -> prefs.edit().putBoolean("ownIcons", own).putString("pack", pack).apply(); reload.trySend(Unit) }
                }
                var drawn = Triple(state.ownIcons, Style.dark, state.pack)
                for (request in reload) {
                    val changed = stale.toSet()
                    val newDay = LocalDate.now() != day
                    day = LocalDate.now()
                    stale.clear()
                    val look = Triple(state.ownIcons, resources.configuration.isNightModeActive, state.pack)
                    // A pack that was updated, or removed, changes every icon.
                    val keep = if (look != drawn || look.third in changed) emptyMap() else state.apps.filterValues { it.info.componentName.packageName.let { name -> name !in changed && !(newDay && isCalendar(name)) } }
                    state.packs = withContext(Dispatchers.IO) { iconPacks(this@HomeActivity) }
                    val apps = withContext(Dispatchers.Default) { loadApps(this@HomeActivity, (Style.Icon.value * resources.displayMetrics.density).toInt(), look.first, look.second, look.third?.let { loadIconPack(this@HomeActivity, it) }, keep) }
                    snapshotFlow { state.dragged }.first { it == null } // never move icons under a finger
                    drawn = look
                    if (Style.dark != look.second) { widgets.restyle(); Style.dark = look.second }
                    state.apps = apps.associateBy { it.key }
                    val first = layout.known.isEmpty()
                    var next = layout.reconcile(apps.map { it.key })
                    if (first) next = next.withDefaultDock(apps).insert(OwnWidget.Today.item, 0, 0)
                    // Widgets whose app is gone leave too.
                    next = next.items.filterIsInstance<WidgetItem>().filter { it.widget > 0 && widgets.info(it.widget) == null }.fold(next) { l, item -> l.remove(item.id) }
                    if (next != layout) save(next)
                    if (!state.editing) state.dropEmptyPages()
                }
            }
            val bright = state.wallpaper?.bright == true
            // The status bar sits on the wallpaper, or on the veil while something is open.
            val darkBars by remember(bright) { derivedStateOf { if (state.depth() > .5f) !Style.dark else bright } }
            LaunchedEffect(darkBars) {
                WindowCompat.getInsetsController(window, view).run { isAppearanceLightStatusBars = darkBars; isAppearanceLightNavigationBars = darkBars }
            }
            LifecycleResumeEffect(Unit) {
                state.returned()
                onPauseOrDispose {}
            }
            var alsoLock by rememberSaveable { mutableStateOf(false) }
            val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
                if (uri != null) scope.launch {
                    runCatching {
                        state.wallpaper = withContext(Dispatchers.IO) { saveWallpaper(this@HomeActivity, uri) }
                        if (alsoLock) withContext(Dispatchers.IO) { setLockWallpaper(this@HomeActivity, uri) }
                    }.onFailure { Toast.makeText(this@HomeActivity, "Can't use that picture", Toast.LENGTH_SHORT).show() }
                }
            }
            val layoutPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) scope.launch {
                    runCatching {
                        load(withContext(Dispatchers.IO) { checkNotNull(contentResolver.openInputStream(uri)).use { it.reader().readText() } }, state)
                    }.onFailure { Toast.makeText(this@HomeActivity, "Can't use that layout", Toast.LENGTH_SHORT).show() }
                }
            }
            // Always on: Back must never leave Home.
            BackHandler { state.closeTop() }
            HomeScreen(
                state,
                pickWallpaper = { alsoLock = it; picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                pickLayout = { layoutPicker.launch(arrayOf("*/*")) }, // file apps disagree on the type of .json
            )
        }
    }

    private fun save(next: Layout) {
        fun Layout.widgets() = items.filterIsInstance<WidgetItem>().map { it.widget }.toSet()
        val gone = layout.widgets() - next.widgets()
        layout = next
        if (gone.isNotEmpty()) widgets.keepOnly(next.widgets())
        prefs.edit().putString("layout", next.toJson()).apply()
    }

    /** Replaces Home by the layout in [text]. Apps it leaves out stay in Search. Changes nothing when it throws. */
    private fun load(text: String, state: HomeState) {
        val (file, phoneWidgets) = Layout.fromFile(text)
        require(file.items.none { it is WidgetItem && OwnWidget.of(it.widget) == null })
        check(state.apps.isNotEmpty())
        val next = file.reconcile(state.apps.keys.toList(), addNew = false)
        require(next.items.isNotEmpty())
        state.doneEditing()
        wanted.clear()
        wanted += phoneWidgets
        save(next)
        state.goHome()
        addWanted()
    }

    private fun addWanted() {
        while (wanted.isNotEmpty()) {
            widgets.find(wanted.first().provider)?.let { return widgets.add(it) }
            skipWanted() // its app is not on this phone
        }
        home?.dropEmptyPages()
    }

    /** The widgets after it on its page move up into its place. */
    private fun skipWanted() {
        val skipped = wanted.removeFirst()
        wanted.replaceAll { if (it.page == skipped.page) it.copy(index = it.index - 1) else it }
    }

    private fun widgetDone(id: Int, info: AppWidgetProviderInfo?) {
        val next = wanted.firstOrNull()
        if (next == null) {
            if (info != null) home?.addWidget(id, info)
            return
        }
        if (info != null) {
            wanted.removeFirst()
            save(layout.insert(WidgetItem(id, next.w, next.h), next.page, next.index))
        } else skipWanted()
        addWanted()
    }

    /** Phone, messages, browser and camera, whichever apps the phone uses for them. */
    private fun Layout.withDefaultDock(apps: List<App>): Layout = listOf(
        Intent(Intent.ACTION_DIAL),
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING),
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER),
        Intent("android.media.action.STILL_IMAGE_CAMERA"),
    ).mapNotNull { intent ->
        val name = packageManager.resolveActivity(intent, 0)?.activityInfo?.packageName
        apps.find { it.info.componentName.packageName == name }?.key
    }.distinct().fold(this) { layout, key -> layout.removeApp(key).insertDock(AppItem(key), DOCK_SIZE) }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (newConfig.isNightModeActive != Style.dark) reload.trySend(Unit)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Home pressed while already on Home. Coming back from an app keeps the page that was showing.
        if (hasWindowFocus()) home?.goHome()
    }

    @Deprecated("Widgets still answer this way")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        widgets.onResult(requestCode, resultCode == RESULT_OK)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("widget", widgets.pending)
    }

    override fun onStart() {
        super.onStart()
        widgets.start()
    }

    override fun onStop() {
        super.onStop()
        widgets.stop()
        home?.left()
    }

    override fun onDestroy() {
        super.onDestroy()
        getSystemService(LauncherApps::class.java).unregisterCallback(packages)
        unregisterReceiver(profiles)
    }
}
