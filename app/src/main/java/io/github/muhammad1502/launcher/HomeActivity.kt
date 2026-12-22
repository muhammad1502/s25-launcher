package io.github.muhammad1502.launcher

import android.content.Intent
import android.content.pm.LauncherApps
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HomeActivity : ComponentActivity() {
    private val prefs by lazy { getSharedPreferences("home", MODE_PRIVATE) }
    private var layout by mutableStateOf(Layout())
    private val reload = Channel<Unit>(Channel.CONFLATED)
    private var home: HomeState? = null

    private val packages = object : LauncherApps.Callback() {
        override fun onPackageRemoved(name: String, user: UserHandle) = changed()
        override fun onPackageAdded(name: String, user: UserHandle) = changed()
        override fun onPackageChanged(name: String, user: UserHandle) = changed()
        override fun onPackagesAvailable(names: Array<String>, user: UserHandle, replacing: Boolean) = changed()
        override fun onPackagesUnavailable(names: Array<String>, user: UserHandle, replacing: Boolean) = changed()
        private fun changed() { reload.trySend(Unit) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(clear, clear)
        window.isNavigationBarContrastEnforced = false
        prefs.getString("layout", null)?.let { layout = Layout.fromJson(it) }
        getSystemService(LauncherApps::class.java).registerCallback(packages, Handler(Looper.getMainLooper()))

        setContent {
            val scope = rememberCoroutineScope()
            val view = LocalView.current
            val haptics = LocalHapticFeedback.current
            val pager = rememberPagerState { layout.pages.size }
            val state = remember { HomeState(view, scope, pager, haptics, { layout }, ::save).also { home = it } }

            LaunchedEffect(Unit) {
                launch { state.wallpaper = withContext(Dispatchers.IO) { loadWallpaper(this@HomeActivity) } }
                reload.trySend(Unit)
                for (request in reload) {
                    val apps = withContext(Dispatchers.Default) { loadApps(this@HomeActivity, (62 * resources.displayMetrics.density).toInt()) }
                    state.apps = apps.associateBy { it.key }
                    val first = layout.known.isEmpty()
                    var next = layout.reconcile(apps.map { it.key })
                    if (first) next = next.withDefaultDock(apps)
                    if (next != layout) save(next)
                }
            }
            LifecycleResumeEffect(Unit) {
                state.returned()
                onPauseOrDispose {}
            }
            val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
                if (uri != null) scope.launch {
                    runCatching { withContext(Dispatchers.IO) { saveWallpaper(this@HomeActivity, uri) } }
                        .onSuccess { state.wallpaper = it }
                        .onFailure { Toast.makeText(this@HomeActivity, "Can't use that picture", Toast.LENGTH_SHORT).show() }
                }
            }
            // Always on: Back must never leave Home.
            BackHandler { state.closeTop() }
            HomeScreen(state) { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        }
    }

    private fun save(next: Layout) {
        layout = next
        prefs.edit().putString("layout", next.toJson()).apply()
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Home pressed while already on Home. Coming back from an app keeps the page that was showing.
        if (hasWindowFocus()) home?.goHome()
    }

    override fun onStop() {
        super.onStop()
        home?.left()
    }

    override fun onDestroy() {
        super.onDestroy()
        getSystemService(LauncherApps::class.java).unregisterCallback(packages)
    }
}
