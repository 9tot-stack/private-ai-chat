package com.privateai.chat

import android.content.Context
import com.privateai.chat.core.AppSettings
import com.privateai.chat.core.BrowserEngine
import com.privateai.chat.core.LocationPermission
import com.privateai.chat.core.ModelChoice
import com.privateai.chat.core.SearchPermission
import com.privateai.chat.core.SearchSource
import com.privateai.chat.core.SecureStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Settings are saved on this phone only. The Brave API key is kept in the encrypted store;
 * the other choices are plain preferences (they contain nothing personal).
 */
class SettingsManager(context: Context, private val secure: SecureStore) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()
    val current: AppSettings get() = _settings.value

    private fun load() = AppSettings(
        searchPermission = enumOr(prefs.getString(KEY_SEARCH, null), SearchPermission.ALWAYS_ASK),
        locationPermission = enumOr(prefs.getString(KEY_LOCATION, null), LocationPermission.NEVER),
        searchSource = enumOr(prefs.getString(KEY_SOURCE, null), BuildConfigDefaults.searchSource),
        braveApiKey = secure.read(BRAVE_KEY_FILE) ?: BuildConfigDefaults.braveApiKey,
        modelChoice = enumOr(prefs.getString(KEY_MODEL, null), ModelChoice.AUTO),
        browserEngine = enumOr(prefs.getString(KEY_ENGINE, null), BrowserEngine.GOOGLE),
        useWikipedia = prefs.getBoolean(KEY_WIKIPEDIA, true),
    )

    fun update(change: (AppSettings) -> AppSettings) {
        val new = change(current)
        prefs.edit()
            .putString(KEY_SEARCH, new.searchPermission.name)
            .putString(KEY_LOCATION, new.locationPermission.name)
            .putString(KEY_SOURCE, new.searchSource.name)
            .putString(KEY_MODEL, new.modelChoice.name)
            .putString(KEY_ENGINE, new.browserEngine.name)
            .putBoolean(KEY_WIKIPEDIA, new.useWikipedia)
            .apply()
        if (new.braveApiKey != current.braveApiKey) {
            if (new.braveApiKey.isBlank()) secure.delete(BRAVE_KEY_FILE) else secure.write(BRAVE_KEY_FILE, new.braveApiKey.trim())
        }
        _settings.value = new
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        name?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: default

    private companion object {
        const val KEY_SEARCH = "search_permission"
        const val KEY_LOCATION = "location_permission"
        const val KEY_SOURCE = "search_source"
        const val KEY_MODEL = "model_choice"
        const val KEY_ENGINE = "browser_engine"
        const val KEY_WIKIPEDIA = "use_wikipedia"
        const val BRAVE_KEY_FILE = "brave_key"
    }
}

/** Defaults for the shipped build. Change here to ship in-chat results with a bundled key. */
object BuildConfigDefaults {
    val searchSource = SearchSource.BROWSER
    const val braveApiKey = ""
}
