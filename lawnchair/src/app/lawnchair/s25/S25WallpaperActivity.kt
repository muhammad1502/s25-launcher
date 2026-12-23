package app.lawnchair.s25

import android.app.AlertDialog
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import com.android.launcher3.R
import com.android.launcher3.Utilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Picks a photo for Home, or for Home and the lock screen. Android's own photo picker needs no permission. */
class S25WallpaperActivity : ComponentActivity() {
    private var photo: Uri? = null
    private val picker = registerForActivityResult(PickVisualMedia()) { if (it == null) finish() else ask(it) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
        else savedInstanceState.getParcelable(PHOTO, Uri::class.java)?.let(::ask)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putParcelable(PHOTO, photo)
    }

    private fun ask(photo: Uri) {
        this.photo = photo
        AlertDialog.Builder(this, if (Utilities.isDarkTheme(this)) android.R.style.Theme_DeviceDefault_Dialog_Alert else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
            .setTitle(R.string.s25_wallpaper_for)
            .setItems(arrayOf(getString(R.string.s25_wallpaper_home), getString(R.string.s25_wallpaper_both))) { _, which -> this.photo = null; use(photo, lock = which == 1) }
            .setOnCancelListener { finish() }
            .show()
    }

    /** Not in the scope of this activity: a new wallpaper brings new colors, for which Android restarts it halfway. */
    private fun use(photo: Uri, lock: Boolean) = MainScope().launch {
        try {
            withContext(Dispatchers.IO) { S25Backdrop.choose(applicationContext, photo, lock) }
        } catch (e: Exception) {
            Log.w("S25Wallpaper", "Could not set the wallpaper", e)
            Toast.makeText(applicationContext, R.string.s25_wallpaper_failed, Toast.LENGTH_LONG).show()
        }
        finish()
    }

    private companion object {
        const val PHOTO = "photo"
    }
}
