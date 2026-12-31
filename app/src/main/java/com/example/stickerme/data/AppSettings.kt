package com.example.stickerme.data

import android.content.Context
import android.content.SharedPreferences
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.edit
import androidx.core.os.LocaleListCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class ThemeMode(val storageValue: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    fun resolveDarkTheme(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }

    fun toNightMode(): Int = when (this) {
        SYSTEM -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
        DARK -> AppCompatDelegate.MODE_NIGHT_YES
    }

    companion object {
        fun fromStorage(value: String?): ThemeMode =
            entries.firstOrNull { it.storageValue == value } ?: SYSTEM
    }
}

enum class AppLanguage(val tag: String) {
    SYSTEM(""),
    ENGLISH("en"),
    INDONESIAN("id");

    companion object {
        fun fromTag(tag: String): AppLanguage {
            val primary = tag.trim()
                .lowercase(Locale.ROOT)
                .substringBefore(',')
                .substringBefore('-')
            return when (primary) {
                "en" -> ENGLISH
                "id", "in" -> INDONESIAN
                else -> SYSTEM
            }
        }
    }
}

/**
 * Stores user appearance preferences separately from `stickerme_prefs`
 * so Reset All Data never clears theme or language selections.
 */
class AppSettings(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _themeMode = MutableStateFlow(readThemeMode())
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    init {
        applyNightMode(_themeMode.value)
    }

    fun setThemeMode(mode: ThemeMode) {
        if (_themeMode.value != mode) {
            _themeMode.value = mode
        }
        prefs.edit { putString(KEY_THEME_MODE, mode.storageValue) }
        applyNightMode(mode)
    }

    fun getCurrentLanguage(): AppLanguage =
        AppLanguage.fromTag(AppCompatDelegate.getApplicationLocales().toLanguageTags())

    fun setLanguage(lang: AppLanguage) {
        if (getCurrentLanguage() == lang) return
        val locales = if (lang == AppLanguage.SYSTEM) {
            LocaleListCompat.getEmptyLocaleList()
        } else {
            LocaleListCompat.forLanguageTags(lang.tag)
        }
        AppCompatDelegate.setApplicationLocales(locales)
    }

    private fun readThemeMode(): ThemeMode =
        ThemeMode.fromStorage(prefs.getString(KEY_THEME_MODE, null))

    private fun applyNightMode(mode: ThemeMode) {
        val target = mode.toNightMode()
        val current = AppCompatDelegate.getDefaultNightMode()
        if (current == target) return
        if (mode == ThemeMode.SYSTEM && current == AppCompatDelegate.MODE_NIGHT_UNSPECIFIED) return
        AppCompatDelegate.setDefaultNightMode(target)
    }

    companion object {
        const val PREFS_NAME = "stickerme_settings"
        private const val KEY_THEME_MODE = "theme_mode"
    }
}
