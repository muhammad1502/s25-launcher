package app.lawnchair.s25

import android.content.ContentUris
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.android.launcher3.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Shows nothing but the wallpaper and makes glass from the screenshot the user takes of it. Apps cannot read a moving
 * wallpaper, and One UI runs even a photo as one when it has layers.
 */
class S25GlassActivity : ComponentActivity() {
    private var opened = 0L
    private var busy = false
    private val taken = ScreenCaptureCallback { use() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        opened = System.currentTimeMillis() / 1000
        val hint = TextView(this).apply {
            setText(R.string.s25_glass_hint)
            gravity = Gravity.CENTER
            textSize = 20f
            setTextColor(S25Theme.Dark.ink)
            setShadowLayer(12f, 0f, 0f, S25Theme.Light.ink)
            val side = (40 * resources.displayMetrics.density).toInt()
            setPadding(side, 0, side, 0)
        }
        setContentView(hint)
        window.insetsController?.run {
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsets.Type.systemBars())
        }
        // It would be in the picture.
        hint.animate().alpha(0f).setStartDelay(HINT_MS).withEndAction { hint.text = null }
    }

    override fun onStart() {
        super.onStart()
        registerScreenCaptureCallback(mainExecutor, taken)
    }

    override fun onStop() {
        super.onStop()
        unregisterScreenCaptureCallback(taken)
        if (!isChangingConfigurations) finish()
    }

    /** Android tells of the screenshot before its file is ready. */
    private fun use() {
        if (busy) return
        busy = true
        lifecycleScope.launch {
            val done = withContext(Dispatchers.IO) {
                try {
                    var photo: Uri? = null
                    for (attempt in 1..40) {
                        photo = newest()
                        if (photo != null) break
                        delay(250)
                    }
                    photo?.let { S25Backdrop.keep(applicationContext, it) } != null
                } catch (e: Exception) {
                    Log.w("S25Glass", "Could not use the screenshot", e)
                    false
                }
            }
            Toast.makeText(applicationContext, if (done) R.string.s25_glass_done else R.string.s25_wallpaper_failed, Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun newest(): Uri? {
        val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val where = "${MediaStore.MediaColumns.DATE_ADDED} >= ? AND ${MediaStore.MediaColumns.IS_PENDING} = 0 AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE '%Screenshots%'"
        return contentResolver.query(images, arrayOf(MediaStore.MediaColumns._ID), where, arrayOf("$opened"), "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use {
            if (it.moveToFirst()) ContentUris.withAppendedId(images, it.getLong(0)) else null
        }
    }

    private companion object {
        const val HINT_MS = 3500L
    }
}
