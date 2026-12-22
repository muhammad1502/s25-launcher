package io.github.muhammad1502.launcher

import android.app.Activity
import android.app.ActivityOptions
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.Process
import android.util.SizeF
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

/** One entry of the widget list. */
class WidgetChoice(val info: AppWidgetProviderInfo, val app: String, val label: String)

/** The phone's own widgets, Samsung's included. Android draws and updates them; Home gives them a place. */
class Widgets(
    private val activity: Activity,
    /** Adding a widget ended; without info it was refused or failed. */
    private val done: (id: Int, AppWidgetProviderInfo?) -> Unit,
) {
    private val manager = AppWidgetManager.getInstance(activity)
    private val host = AppWidgetHost(activity.applicationContext, 1)
    private val views = mutableMapOf<Int, AppWidgetHostView>()
    /** The widget waiting for a permission or setup screen, 0 if none. Saved by the activity. */
    var pending = 0
    val packages get() = activity.packageManager

    // Android throws when the updates that piled up do not fit in one message; they arrive with the next change instead.
    fun start() { runCatching { host.startListening() } }
    fun stop() { runCatching { host.stopListening() } }

    fun info(id: Int): AppWidgetProviderInfo? = manager.getAppWidgetInfo(id)

    fun find(provider: String): AppWidgetProviderInfo? {
        val name = ComponentName.unflattenFromString(provider)
        return manager.getInstalledProvidersForProfile(Process.myUserHandle()).find { it.provider == name }
    }

    /** The live view of a widget, kept while it moves between pages. */
    fun view(id: Int): FrameLayout {
        val view = views.getOrPut(id) {
            host.createView(activity, id, info(id)).apply { setPadding(0, 0, 0, 0) }
        }
        (view.parent as? ViewGroup)?.removeView(view)
        return FrameLayout(activity).apply { addView(view) }
    }

    /** The phone's widgets have light and dark versions too: new views pick the right one. */
    fun restyle() = views.clear()

    fun resized(id: Int, width: Float, height: Float) {
        views[id]?.updateAppWidgetSize(Bundle(), listOf(SizeF(width, height)))
    }

    /** True when something inside the widget scrolls, so a vertical swipe belongs to it. */
    fun scrolls(id: Int): Boolean {
        fun check(view: android.view.View): Boolean =
            view.canScrollVertically(1) || view.canScrollVertically(-1) || view is ViewGroup && (0 until view.childCount).any { check(view.getChildAt(it)) }
        return views[id]?.let(::check) == true
    }

    /** Lets go of every widget that is no longer on Home. */
    fun keepOnly(ids: Set<Int>) = host.appWidgetIds.filter { it !in ids && it != pending }.forEach {
        host.deleteAppWidgetId(it)
        views.remove(it)
    }

    /** Slow: call off the main thread. */
    fun choices(): List<WidgetChoice> {
        return activity.getSystemService(LauncherApps::class.java).profiles
            .flatMap { manager.getInstalledProvidersForProfile(it) }
            .filter {
                it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0 &&
                    it.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_HIDE_FROM_PICKER == 0
            }
            .map { WidgetChoice(it, it.activityInfo.applicationInfo.loadLabel(packages).toString(), it.loadLabel(packages)) }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, WidgetChoice::app).thenBy(String.CASE_INSENSITIVE_ORDER, WidgetChoice::label))
    }

    /** Slow. shortcut: shows the app's icon for widgets that only offer a live preview, add previewLayout if many do. */
    fun preview(info: AppWidgetProviderInfo): ImageBitmap? = runCatching {
        val image = info.loadPreviewImage(activity, 0) ?: info.loadIcon(activity, 0) ?: return null
        val scale = minOf(1f, 480f / maxOf(image.intrinsicWidth, image.intrinsicHeight, 1))
        val width = (image.intrinsicWidth * scale).toInt().coerceAtLeast(1)
        val height = (image.intrinsicHeight * scale).toInt().coerceAtLeast(1)
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            image.setBounds(0, 0, width, height)
            image.draw(Canvas(it))
        }.asImageBitmap()
    }.getOrNull()

    fun add(info: AppWidgetProviderInfo) {
        if (pending != 0) host.deleteAppWidgetId(pending)
        pending = host.allocateAppWidgetId()
        if (manager.bindAppWidgetIdIfAllowed(pending, info.profile, info.provider, null)) setUp()
        else try {
            activity.startActivityForResult(
                Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pending)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile),
                BIND,
            )
        } catch (e: ActivityNotFoundException) { // no permission screen on this phone
            failed()
            cancel()
        }
    }

    private fun setUp() {
        val info = info(pending) ?: return cancel()
        val optional = AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE or AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL
        if (info.configure == null || info.widgetFeatures and optional == optional || !configure(pending, SET_UP)) finish()
    }

    fun canConfigure(id: Int) = info(id)?.let {
        it.configure != null && it.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0
    } == true

    fun configure(id: Int, request: Int = CHANGE): Boolean = try {
        val options = ActivityOptions.makeBasic()
            .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
        host.startAppWidgetConfigureActivityForResult(activity, id, 0, request, options.toBundle())
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }

    fun onResult(request: Int, ok: Boolean) {
        if (pending == 0) return
        when (request) {
            BIND -> if (ok) setUp() else cancel()
            SET_UP -> if (ok) finish() else cancel()
        }
    }

    private fun finish() {
        val id = pending
        pending = 0
        val info = info(id)
        if (info == null) failed()
        done(id, info)
    }

    private fun failed() = Toast.makeText(activity, "Can't add that widget", Toast.LENGTH_SHORT).show()

    private fun cancel() {
        host.deleteAppWidgetId(pending)
        pending = 0
        done(0, null)
    }

    private companion object {
        const val BIND = 1
        const val SET_UP = 2
        const val CHANGE = 3
    }
}
