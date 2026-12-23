package app.lawnchair.gestures.handlers

import android.Manifest
import android.content.Context
import app.lawnchair.LawnchairLauncher
import app.lawnchair.animateToAllApps
import app.lawnchair.preferences.PreferenceManager
import app.lawnchair.search.algorithms.engine.provider.ContactsSearchProvider

class OpenAppSearchGestureHandler(context: Context) : GestureHandler(context) {

    override suspend fun onTrigger(launcher: LawnchairLauncher) {
        val searchUiManager = launcher.appsView.searchUiManager
        searchUiManager.setDirectFocus(true)
        searchUiManager.editText?.showKeyboard()
        launcher.animateToAllApps()
        val prefs = PreferenceManager.getInstance(launcher)
        if (prefs.askedForContacts.get() || !prefs.searchResultPeople.get() || ContactsSearchProvider.checkPermission(launcher)) return
        prefs.askedForContacts.set(true)
        launcher.requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 0)
    }
}
