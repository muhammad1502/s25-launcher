package app.lawnchair.search.algorithms.engine.provider

import android.content.Context
import android.provider.Settings
import android.util.Log
import app.lawnchair.preferences.PreferenceManager
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.search.algorithms.data.SettingInfo
import app.lawnchair.search.algorithms.engine.SearchProvider
import app.lawnchair.search.algorithms.engine.SearchResult
import com.android.launcher3.R
import java.lang.reflect.Modifier
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext

object SettingsSearchProvider : SearchProvider {

    override val id: String = "settings"

    override fun search(
        context: Context,
        query: String,
    ): Flow<List<SearchResult>> = flow {
        // We get the preference manager instance when needed, using the passed context.
        val prefs = PreferenceManager.getInstance(context)
        val prefs2 = PreferenceManager2.getInstance(context)

        if (query.isBlank() || !prefs.searchResultSettingsEntry.get()) {
            emit(emptyList())
            return@flow
        }

        val maxResults = prefs2.maxSettingsEntryResultCount.firstCached()
        val known = findKnownSettings(context, query)
        val settingsInfoList = known.take(maxResults).ifEmpty {
            // Android's own names for every page, which are not made to be read; a few letters fit too many of them.
            if (query.trim().length > 3) findSettingsByNameAndAction(query, maxResults) else emptyList()
        }

        val searchResults = settingsInfoList.map { settingInfo ->
            SearchResult.Setting(data = settingInfo)
        }
        emit(searchResults)
    }
}

/** By the name One UI gives them, or another word for them. Those whose name starts with what is typed come first. */
private fun findKnownSettings(context: Context, query: String): List<SettingInfo> {
    val typed = query.trim().lowercase().replace("-", "")
    return context.resources.getStringArray(R.array.s25_settings).mapNotNull { line ->
        val (action, name, words) = line.split('|')
        val rank = when {
            name.lowercase().replace("-", "").startsWith(typed) -> 0
            " $name".lowercase().replace("-", "").contains(" $typed") -> 1
            // Two letters begin too many of the other words.
            typed.length > 2 && " $words".lowercase().replace("-", "").contains(" $typed") -> 2
            else -> return@mapNotNull null
        }
        val page = runCatching { Settings::class.java.getField("ACTION_${action}_SETTINGS") }.recoverCatching { Settings::class.java.getField("ACTION_$action") }.getOrNull()
        val full = page?.get(null) as? String ?: "android.settings.${action}_SETTINGS"
        rank to SettingInfo(full, name, full)
    }.sortedBy { it.first }.map { it.second }
}

private suspend fun findSettingsByNameAndAction(query: String, max: Int): List<SettingInfo> = try {
    if (query.isBlank() || max <= 0) {
        emptyList()
    } else {
        withContext(
            Dispatchers.IO + CoroutineExceptionHandler { _, e ->
                Log.e("SettingSearch", "Something went wrong ", e)
            },
        ) {
            Settings::class.java.fields
                .asSequence()
                .filter {
                    it.type == String::class.java &&
                        Modifier.isStatic(it.modifiers) &&
                        it.name.startsWith("ACTION_")
                }
                .map { it.name to it.get(null) as String }
                .filter { (name, action) ->
                    name.contains(query, ignoreCase = true) &&
                        !action.contains("REQUEST", ignoreCase = true) &&
                        !name.contains("REQUEST", ignoreCase = true) &&
                        !action.contains("PERMISSION", ignoreCase = true) &&
                        !name.contains("DETAIL", ignoreCase = true) &&
                        !name.contains("REMOTE", ignoreCase = true)
                }
                .map { (name, action) ->
                    val id = name + action
                    val requiresUri = action.contains("URI")
                    SettingInfo(id, name, action, requiresUri)
                }
                .toList().take(max)
        }
    }
} catch (e: Exception) {
    Log.e("SettingSearch", "Something went wrong ", e)
    emptyList()
}
