package com.jarvis.assistant.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Stores editable user-chosen default apps (e.g., preferred music app) remembered across sessions. */
class AppPreferencesStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _musicAppPackage = MutableStateFlow(prefs.getString(KEY_MUSIC_PKG, null)?.takeIf { it.isNotBlank() })
    val musicAppPackage: StateFlow<String?> = _musicAppPackage.asStateFlow()

    private val _musicAppLabel = MutableStateFlow(prefs.getString(KEY_MUSIC_LABEL, null)?.takeIf { it.isNotBlank() })
    val musicAppLabel: StateFlow<String?> = _musicAppLabel.asStateFlow()

    fun setMusicApp(packageName: String, label: String) {
        prefs.edit()
            .putString(KEY_MUSIC_PKG, packageName.trim())
            .putString(KEY_MUSIC_LABEL, label.trim())
            .apply()
        _musicAppPackage.value = packageName.trim()
        _musicAppLabel.value = label.trim()
    }

    fun clearMusicApp() {
        prefs.edit()
            .remove(KEY_MUSIC_PKG)
            .remove(KEY_MUSIC_LABEL)
            .apply()
        _musicAppPackage.value = null
        _musicAppLabel.value = null
    }

    companion object {
        private const val PREFS_NAME = "jarvis_app_prefs"
        private const val KEY_MUSIC_PKG = "preferred_music_pkg"
        private const val KEY_MUSIC_LABEL = "preferred_music_label"
    }
}
