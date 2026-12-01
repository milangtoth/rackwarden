package com.milangtoth.rackwarden.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.milangtoth.rackwarden.util.ServiceType
import com.milangtoth.rackwarden.util.AppIconOption
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

enum class ThemeMode {
    SYSTEM, LIGHT, DARK;

    companion object {
        fun fromString(value: String?): ThemeMode {
            return entries.find { it.name.equals(value, ignoreCase = true) } ?: SYSTEM
        }
    }
}

enum class LanguageMode(val code: String, val flag: String) {
    ITALIAN("it", "🇮🇹"),
    ENGLISH("en", "🇬🇧"),
    FRENCH("fr", "🇫🇷"),
    SPANISH("es", "🇪🇸"),
    GERMAN("de", "🇩🇪");

    companion object {
        fun fromCode(code: String?): LanguageMode {
            return entries.find { it.code.equals(code, ignoreCase = true) } ?: ENGLISH
        }
    }
}

@Singleton
class LocalPreferencesRepository @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    private val dataStore = context.dataStore

    private val THEME_KEY = stringPreferencesKey("theme_mode")
    private val LANG_KEY = stringPreferencesKey("language_mode")
    private val SERVICE_ORDER_KEY = stringPreferencesKey("service_order")
    private val PIN_KEY = stringPreferencesKey("app_pin")
    private val BIOMETRIC_KEY = booleanPreferencesKey("biometric_enabled")
    private val ONBOARDING_COMPLETED_KEY = booleanPreferencesKey("onboarding_completed")
    private val BESZEL_SHOW_CPU_KEY = booleanPreferencesKey("beszel_show_cpu")
    private val BESZEL_SHOW_MEMORY_KEY = booleanPreferencesKey("beszel_show_memory")
    private val BESZEL_SHOW_NETWORK_KEY = booleanPreferencesKey("beszel_show_network")
    private val DOCKHAND_AUTO_REFRESH_KEY = booleanPreferencesKey("dockhand_auto_refresh")
    private val DOCKHAND_REFRESH_INTERVAL_KEY = longPreferencesKey("dockhand_refresh_interval")
    private val DOCKHAND_ACTIVITY_LIMIT_KEY = longPreferencesKey("dockhand_activity_limit")
    private val DOCKHAND_SHOW_RAW_ACTIVITY_KEY = booleanPreferencesKey("dockhand_show_raw_activity")
    private val HOME_CYBERPUNK_CARDS_KEY = booleanPreferencesKey("home_cyberpunk_cards")
    private val APP_ICON_KEY = stringPreferencesKey("app_icon")
    private val DISMISSED_UPDATE_VERSION_KEY = stringPreferencesKey("dismissed_update_version")
    private val UPDATE_LAST_CHECKED_AT_KEY = longPreferencesKey("update_last_checked_at")
    private val UPDATE_AVAILABLE_VERSION_KEY = stringPreferencesKey("update_available_version")
    private val UPDATE_AVAILABLE_URL_KEY = stringPreferencesKey("update_available_url")
    private val UPDATE_AVAILABLE_CHANGELOG_KEY = stringPreferencesKey("update_available_changelog")
    private val DISMISSED_POPUP_VERSION_KEY = stringPreferencesKey("dismissed_popup_version")
    private val MEDIA_ARR_TUTORIAL_DISMISSED_KEY = booleanPreferencesKey("media_arr_tutorial_dismissed")
    private val BACKUP_SELECTED_TYPES_KEY = stringPreferencesKey("backup_selected_service_types")
    private val BACKUP_REMEMBER_SELECTION_KEY = booleanPreferencesKey("backup_remember_selection")

    private val SHARED_FORWARD_AUTH_KEY = booleanPreferencesKey("shared_forward_auth")
    private val BOOKMARKS_IN_APP_KEY = booleanPreferencesKey("bookmarks_open_in_app")

    val sharesForwardAuth: Flow<Boolean> = dataStore.data
        .catch { exception -> if (exception is IOException) emit(emptyPreferences()) else throw exception }
        .map { it[SHARED_FORWARD_AUTH_KEY] ?: true }

    suspend fun setSharesForwardAuth(shared: Boolean) {
        dataStore.edit { it[SHARED_FORWARD_AUTH_KEY] = shared }
    }

    /** Whether bookmarks open in an in-app browser tab instead of the default browser. */
    val bookmarksOpenInApp: Flow<Boolean> = dataStore.data
        .catch { exception -> if (exception is IOException) emit(emptyPreferences()) else throw exception }
        .map { it[BOOKMARKS_IN_APP_KEY] ?: false }

    suspend fun setBookmarksOpenInApp(inApp: Boolean) {
        dataStore.edit { it[BOOKMARKS_IN_APP_KEY] = inApp }
    }

    val themeMode: Flow<ThemeMode> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            ThemeMode.fromString(preferences[THEME_KEY])
        }

    val languageMode: Flow<LanguageMode> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            LanguageMode.fromCode(preferences[LANG_KEY])
        }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { preferences ->
            preferences[THEME_KEY] = mode.name
        }
    }

    suspend fun setLanguageMode(mode: LanguageMode) {
        dataStore.edit { preferences ->
            preferences[LANG_KEY] = mode.code
        }
    }

    val beszelShowCpu: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences -> preferences[BESZEL_SHOW_CPU_KEY] ?: true }

    val beszelShowMemory: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences -> preferences[BESZEL_SHOW_MEMORY_KEY] ?: true }

    val beszelShowNetwork: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences -> preferences[BESZEL_SHOW_NETWORK_KEY] ?: true }

    suspend fun setBeszelShowCpu(value: Boolean) {
        dataStore.edit { preferences -> preferences[BESZEL_SHOW_CPU_KEY] = value }
    }

    suspend fun setBeszelShowMemory(value: Boolean) {
        dataStore.edit { preferences -> preferences[BESZEL_SHOW_MEMORY_KEY] = value }
    }

    suspend fun setBeszelShowNetwork(value: Boolean) {
        dataStore.edit { preferences -> preferences[BESZEL_SHOW_NETWORK_KEY] = value }
    }

    val dockhandAutoRefreshEnabled: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences -> preferences[DOCKHAND_AUTO_REFRESH_KEY] ?: true }

    val dockhandRefreshIntervalSeconds: Flow<Int> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            val value = (preferences[DOCKHAND_REFRESH_INTERVAL_KEY] ?: 45L).toInt()
            value.coerceIn(15, 300)
        }

    val dockhandActivityLimit: Flow<Int> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            val value = (preferences[DOCKHAND_ACTIVITY_LIMIT_KEY] ?: 25L).toInt()
            value.coerceIn(5, 100)
        }

    val dockhandShowRawActivity: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences -> preferences[DOCKHAND_SHOW_RAW_ACTIVITY_KEY] ?: false }

    suspend fun setDockhandAutoRefreshEnabled(value: Boolean) {
        dataStore.edit { preferences -> preferences[DOCKHAND_AUTO_REFRESH_KEY] = value }
    }

    suspend fun setDockhandRefreshIntervalSeconds(value: Int) {
        dataStore.edit { preferences ->
            preferences[DOCKHAND_REFRESH_INTERVAL_KEY] = value.coerceIn(15, 300).toLong()
        }
    }

    suspend fun setDockhandActivityLimit(value: Int) {
        dataStore.edit { preferences ->
            preferences[DOCKHAND_ACTIVITY_LIMIT_KEY] = value.coerceIn(5, 100).toLong()
        }
    }

    suspend fun setDockhandShowRawActivity(value: Boolean) {
        dataStore.edit { preferences -> preferences[DOCKHAND_SHOW_RAW_ACTIVITY_KEY] = value }
    }

    val homeCyberpunkCardsEnabled: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences -> preferences[HOME_CYBERPUNK_CARDS_KEY] ?: false }

    val appIcon: Flow<AppIconOption> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            AppIconOption.fromPersistedValue(preferences[APP_ICON_KEY])
        }

    val mediaArrTutorialDismissed: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences -> preferences[MEDIA_ARR_TUTORIAL_DISMISSED_KEY] ?: false }

    val backupSelectedServiceTypes: Flow<Set<ServiceType>> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            val raw = preferences[BACKUP_SELECTED_TYPES_KEY].orEmpty()
            if (raw.isBlank()) {
                emptySet()
            } else {
                raw.split(',')
                    .mapNotNull(::parseStoredServiceType)
                    .filter { it != ServiceType.UNKNOWN }
                    .toSet()
            }
        }

    val backupRememberSelectionEnabled: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences -> preferences[BACKUP_REMEMBER_SELECTION_KEY] ?: true }

    val serviceOrder: Flow<List<ServiceType>> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            val raw = preferences[SERVICE_ORDER_KEY]
                ?.split(",")
                ?.mapNotNull(::parseStoredServiceType)
                .orEmpty()
            normalizeServiceOrder(raw)
        }

    suspend fun setHomeCyberpunkCardsEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[HOME_CYBERPUNK_CARDS_KEY] = enabled
        }
    }

    suspend fun setAppIcon(icon: AppIconOption) {
        dataStore.edit { preferences ->
            preferences[APP_ICON_KEY] = icon.persistedValue
        }
    }

    suspend fun setMediaArrTutorialDismissed(dismissed: Boolean) {
        dataStore.edit { preferences ->
            preferences[MEDIA_ARR_TUTORIAL_DISMISSED_KEY] = dismissed
        }
    }

    suspend fun setBackupSelectedServiceTypes(types: Set<ServiceType>) {
        dataStore.edit { preferences ->
            val normalized = types
                .asSequence()
                .filter { it != ServiceType.UNKNOWN }
                .map { it.name }
                .sorted()
                .toList()
            if (normalized.isEmpty()) {
                preferences.remove(BACKUP_SELECTED_TYPES_KEY)
            } else {
                preferences[BACKUP_SELECTED_TYPES_KEY] = normalized.joinToString(",")
            }
        }
    }

    suspend fun setBackupRememberSelectionEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[BACKUP_REMEMBER_SELECTION_KEY] = enabled
        }
    }

    val dismissedUpdateVersion: Flow<String?> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences -> preferences[DISMISSED_UPDATE_VERSION_KEY] }

    suspend fun setDismissedUpdateVersion(version: String?) {
        dataStore.edit { preferences ->
            if (version.isNullOrBlank()) {
                preferences.remove(DISMISSED_UPDATE_VERSION_KEY)
            } else {
                preferences[DISMISSED_UPDATE_VERSION_KEY] = version
            }
        }
    }

    val updateLastCheckedAt: Flow<Long?> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences -> preferences[UPDATE_LAST_CHECKED_AT_KEY] }

    suspend fun setUpdateLastCheckedAt(timestampMillis: Long?) {
        dataStore.edit { preferences ->
            if (timestampMillis == null) {
                preferences.remove(UPDATE_LAST_CHECKED_AT_KEY)
            } else {
                preferences[UPDATE_LAST_CHECKED_AT_KEY] = timestampMillis
            }
        }
    }

    val updateAvailableVersion: Flow<String?> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences -> preferences[UPDATE_AVAILABLE_VERSION_KEY] }

    val updateAvailableUrl: Flow<String?> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences -> preferences[UPDATE_AVAILABLE_URL_KEY] }

    val updateAvailableChangelog: Flow<String?> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences -> preferences[UPDATE_AVAILABLE_CHANGELOG_KEY] }

    val dismissedPopupVersion: Flow<String?> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences -> preferences[DISMISSED_POPUP_VERSION_KEY] }

    suspend fun setAvailableUpdate(version: String?, url: String?, changelog: String? = null) {
        dataStore.edit { preferences ->
            if (version.isNullOrBlank()) {
                preferences.remove(UPDATE_AVAILABLE_VERSION_KEY)
                preferences.remove(UPDATE_AVAILABLE_URL_KEY)
                preferences.remove(UPDATE_AVAILABLE_CHANGELOG_KEY)
            } else {
                preferences[UPDATE_AVAILABLE_VERSION_KEY] = version
                if (url.isNullOrBlank()) {
                    preferences.remove(UPDATE_AVAILABLE_URL_KEY)
                } else {
                    preferences[UPDATE_AVAILABLE_URL_KEY] = url
                }
                if (changelog.isNullOrBlank()) {
                    preferences.remove(UPDATE_AVAILABLE_CHANGELOG_KEY)
                } else {
                    preferences[UPDATE_AVAILABLE_CHANGELOG_KEY] = changelog
                }
            }
        }
    }

    suspend fun setDismissedPopupVersion(version: String?) {
        dataStore.edit { preferences ->
            if (version.isNullOrBlank()) {
                preferences.remove(DISMISSED_POPUP_VERSION_KEY)
            } else {
                preferences[DISMISSED_POPUP_VERSION_KEY] = version
            }
        }
    }

    // PIN & Biometric

    val appPin: Flow<String?> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences -> preferences[PIN_KEY] }

    val biometricEnabled: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences -> preferences[BIOMETRIC_KEY] ?: false }

    val hasCompletedOnboarding: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences -> preferences[ONBOARDING_COMPLETED_KEY] ?: false }

    suspend fun savePin(pin: String) {
        dataStore.edit { preferences ->
            preferences[PIN_KEY] = pin
        }
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[BIOMETRIC_KEY] = enabled
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        dataStore.edit { preferences ->
            preferences[ONBOARDING_COMPLETED_KEY] = completed
        }
    }

    suspend fun clearSecurity() {
        dataStore.edit { preferences ->
            preferences.remove(PIN_KEY)
            preferences.remove(BIOMETRIC_KEY)
        }
    }

    private fun normalizeServiceOrder(order: List<ServiceType>): List<ServiceType> {
        val visibleTypes = ServiceType.entries.filter { it != ServiceType.UNKNOWN }
        val unique = buildList {
            order.forEach { type ->
                if (type != ServiceType.UNKNOWN && type !in this) add(type)
            }
        }
        return unique + visibleTypes.filterNot(unique::contains)
    }

    private fun parseStoredServiceType(raw: String): ServiceType? {
        val parsed = ServiceType.fromStoredName(raw)
        return parsed.takeUnless { it == ServiceType.UNKNOWN }
    }
}
