/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 * Copyright (c) 2025-2026. The LibreFit Contributors
 *
 * LibreFit is subject to additional terms covering author attribution and trademark usage;
 * see the ADDITIONAL_TERMS.md and TRADEMARK_POLICY.md files in the project root.
 */

package org.librefit.db.repository

import android.app.Application
import android.icu.util.LocaleData
import android.icu.util.ULocale
import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import org.librefit.enums.userPreferences.Language
import org.librefit.enums.userPreferences.RoutineUpdateMode
import org.librefit.enums.userPreferences.ThemeMode
import org.librefit.enums.userPreferences.UnitSystem
import org.librefit.util.configurationChanges
import java.util.Locale

private val THEME_MODE_KEY = intPreferencesKey("theme_mode")
private val MATERIAL_MODE_KEY = booleanPreferencesKey("material_mode")
private val KEEP_ON_WORKOUT_SCREEN_KEY = booleanPreferencesKey("workout_screen_on")
private val REQUEST_PERMISSIONS_NEXT_TIME_KEY = booleanPreferencesKey("ask_permission_again")
private val REST_TIMER_SOUND_KEY = booleanPreferencesKey("alert_sound")
private val SHOW_WELCOME_SCREEN_KEY = booleanPreferencesKey("show_welcome_screen")
private val IS_SUPPORTER_KEY = booleanPreferencesKey("is_supporter")
private val PAST_VERSION_CODE_KEY = longPreferencesKey("pastVersionCode")
private val IS_WORKOUT_HEADER_STICKY_KEY = booleanPreferencesKey("is_workout_header_sticky")
private val USE_SCROLL_WHEEL_FOR_INPUT_KEY = booleanPreferencesKey("use_number_picker")
private val DISMISS_SCROLL_WHELL_INPUT_AUTOMATICALLY =
    booleanPreferencesKey("dismiss_input_modal_bottom_sheet_automatically_key")
private val SHOW_EXERCISES_IMAGES_KEY = booleanPreferencesKey("show_exercises_images_key")
private val UNIT_SYSTEM_KEY = stringPreferencesKey("unit_system")
private val DEFAULT_BAR_WEIGHT_KEY = doublePreferencesKey("default_bar_weight")
private val ROUTINE_UPDATE_MODE_KEY = stringPreferencesKey("routine_update_mode")
private val SHOW_LIBRARY_KEY = booleanPreferencesKey("show_library")
private val HEALTH_CONNECT_SYNC_KEY = booleanPreferencesKey("health_connect_sync")
private val AUTO_BACKUP_FOLDER_KEY = stringPreferencesKey("auto_backup_folder")
private val LAST_AUTO_BACKUP_KEY = longPreferencesKey("last_auto_backup")
private val AUTO_BACKUP_FAILED_KEY = booleanPreferencesKey("auto_backup_failed")
private val PEBBLE_SYNC_KEY = booleanPreferencesKey("pebble_sync")
/**
 * Central repository managing application-level preferences, including theme, unit systems, and language.
 *
 * It utilizes [DataStore] for persistent storage of user settings and integrates with [AppCompatDelegate]
 * for reactive, system-compliant per-app language management. For unit systems, it leverages
 * [android.icu.util.LocaleData.MeasurementSystem] to infer the user's preferred standard (Metric/Imperial)
 * based on their locale.
 *
 * ### Language Management
 * - **Persistence**: Language tags are managed via [AppCompatDelegate.setApplicationLocales], which
 *   automatically syncs with Android's per-app language system settings.
 * - **Observation**: Current language state is monitored reactively through the [currentLocale]
 *   [Flow], triggered by configuration changes.
 * - **Timing**: [AppCompatDelegate.getApplicationLocales] is only valid after
 *   `Activity.onCreate()`, so [language] must not be read eagerly; it is collected only
 *   while a screen is observing it.
 *
 * @see <a href="https://developer.android.com/reference/android/icu/util/LocaleData.MeasurementSystem">LocaleData.MeasurementSystem</a>
 * @see <a href="https://developer.android.com/guide/topics/resources/app-languages">Per-app languages in system settings</a>
 * @see <a href="https://developer.android.com/reference/androidx/appcompat/app/AppCompatDelegate">AppCompatDelegate</a>
 */
class UserPreferencesRepository(
    private val dataStore: DataStore<Preferences>,
    applicationScope: CoroutineScope,
    application: Application,
) {

    val themeMode: StateFlow<ThemeMode> = dataStore.data
        .map { preferences ->
            ThemeMode.entries.find { it.value == preferences[THEME_MODE_KEY] } ?: ThemeMode.SYSTEM
        }
        .stateIn(
            scope = applicationScope,
            started = SharingStarted.Eagerly,
            initialValue = ThemeMode.SYSTEM
        )

    val materialMode: StateFlow<Boolean> = dataStore.data
        .map { preferences -> preferences[MATERIAL_MODE_KEY] == true }
        .stateIn(
            scope = applicationScope,
            started = SharingStarted.Eagerly,
            initialValue = false
        )

    val workoutScreenOn: StateFlow<Boolean> = dataStore.data
        .map { preferences -> preferences[KEEP_ON_WORKOUT_SCREEN_KEY] != false }
        .stateIn(
            scope = applicationScope,
            started = SharingStarted.Eagerly,
            initialValue = false
        )

    val requestPermissionsNextTime: StateFlow<Boolean> = dataStore.data
        .map { preferences -> preferences[REQUEST_PERMISSIONS_NEXT_TIME_KEY] != false }
        .stateIn(
            scope = applicationScope,
            started = SharingStarted.Eagerly,
            initialValue = false
        )

    val restTimerSoundOn: StateFlow<Boolean> = dataStore.data
        .map { preferences -> preferences[REST_TIMER_SOUND_KEY] != false }
        .stateIn(
            scope = applicationScope,
            started = SharingStarted.Eagerly,
            initialValue = true
        )

    val showWelcomeScreen: StateFlow<Boolean> = dataStore.data
        .map { preferences -> preferences[SHOW_WELCOME_SCREEN_KEY] != false }
        .stateIn(
            scope = applicationScope,
            started = SharingStarted.Eagerly,
            initialValue = false
        )

    // This custom build unlocks everything reserved for supporters (custom exercises, Material
    // You), so it reports a supporter whatever has been stored
    val isSupporter: StateFlow<Boolean> = MutableStateFlow(true).asStateFlow()

    val pastVersionCode: StateFlow<Long> = dataStore.data
        .map { preferences -> preferences[PAST_VERSION_CODE_KEY] ?: -1L }
        .stateIn(
            scope = applicationScope,
            started = SharingStarted.Eagerly,
            initialValue = -1L
        )

    // Off unless turned on: the workout header scrolls away with the list by default
    val isWorkoutHeaderSticky: StateFlow<Boolean> = dataStore.data
        .map { preferences -> preferences[IS_WORKOUT_HEADER_STICKY_KEY] == true }
        .stateIn(
            scope = applicationScope,
            started = SharingStarted.Eagerly,
            initialValue = false
        )

    // On unless turned off: the Library tab is shown in the main screen by default
    /**
     * Whether completed workouts are written to Health Connect. Off until the user turns it on and
     * grants the permission. Refer to [org.librefit.helpers.HealthConnectSync].
     */
    val healthConnectSyncOn: StateFlow<Boolean> = dataStore.data
        .map { preferences -> preferences[HEALTH_CONNECT_SYNC_KEY] == true }
        .stateIn(
            scope = applicationScope,
            started = SharingStarted.Eagerly,
            initialValue = false
        )

    /**
     * The folder chosen for the automatic backups, as a document tree uri, or `null` while they are
     * off. Refer to [org.librefit.helpers.WorkoutBackup].
     */
    val autoBackupFolder: StateFlow<String?> = dataStore.data
        .map { preferences -> preferences[AUTO_BACKUP_FOLDER_KEY] }
        .stateIn(
            scope = applicationScope,
            started = SharingStarted.Eagerly,
            initialValue = null
        )

    /** When the last automatic backup was written, in epoch milliseconds, or `null` if never */
    val lastAutoBackup: StateFlow<Long?> = dataStore.data
        .map { preferences -> preferences[LAST_AUTO_BACKUP_KEY] }
        .stateIn(
            scope = applicationScope,
            started = SharingStarted.Eagerly,
            initialValue = null
        )

    /** Whether the last automatic backup could not be written, e.g. the folder was deleted */
    val autoBackupFailed: StateFlow<Boolean> = dataStore.data
        .map { preferences -> preferences[AUTO_BACKUP_FAILED_KEY] == true }
        .stateIn(
            scope = applicationScope,
            started = SharingStarted.Eagerly,
            initialValue = false
        )

    /**
     * Whether the workout is mirrored to the `librefit-companion` watchapp on a Pebble watch. Off
     * until the user turns it on, refer to [org.librefit.helpers.PebbleSync].
     */
    val pebbleSyncOn: StateFlow<Boolean> = dataStore.data
        .map { preferences -> preferences[PEBBLE_SYNC_KEY] == true }
        .stateIn(
            scope = applicationScope,
            started = SharingStarted.Eagerly,
            initialValue = false
        )

    val showLibrary: StateFlow<Boolean> = dataStore.data
        .map { preferences -> preferences[SHOW_LIBRARY_KEY] != false }
        .stateIn(
            scope = applicationScope,
            started = SharingStarted.Eagerly,
            initialValue = true
        )

    val useScrollWheelForInput: StateFlow<Boolean> = dataStore.data
        .map { preferences -> preferences[USE_SCROLL_WHEEL_FOR_INPUT_KEY] != false }
        .stateIn(
            scope = applicationScope,
            started = SharingStarted.Eagerly,
            initialValue = true
        )

    val showExercisesImages: StateFlow<Boolean?> = dataStore.data
        .map { preferences -> preferences[SHOW_EXERCISES_IMAGES_KEY] }
        .stateIn(
            scope = applicationScope,
            started = SharingStarted.Eagerly,
            initialValue = null
        )

    val dismissScrollWheelInputAutomatically: StateFlow<Boolean> = dataStore.data
        .map { preferences -> preferences[DISMISS_SCROLL_WHELL_INPUT_AUTOMATICALLY] == true }
        .stateIn(
            scope = applicationScope,
            started = SharingStarted.Eagerly,
            initialValue = false
        )

    val unitSystem: StateFlow<UnitSystem> = dataStore.data
        .map { preferences ->
            runCatching {
                UnitSystem.valueOf(preferences[UNIT_SYSTEM_KEY]!!)
            }.getOrDefault(resolveDefaultUnitSystem())
        }
        .stateIn(
            scope = applicationScope,
            started = SharingStarted.Eagerly,
            initialValue = resolveDefaultUnitSystem()
        )

    val defaultBarWeight: StateFlow<Double?> = dataStore.data
        .map { preferences ->
            preferences[DEFAULT_BAR_WEIGHT_KEY]
        }
        .stateIn(
            scope = applicationScope,
            started = SharingStarted.Eagerly,
            initialValue = null
        )

    val routineUpdateMode: StateFlow<RoutineUpdateMode> = dataStore.data
        .map { preferences ->
            runCatching {
                RoutineUpdateMode.valueOf(preferences[ROUTINE_UPDATE_MODE_KEY]!!)
            }.getOrDefault(RoutineUpdateMode.NEVER)
        }
        .stateIn(
            scope = applicationScope,
            started = SharingStarted.Eagerly,
            initialValue = RoutineUpdateMode.NEVER
        )


    private fun resolveDefaultUnitSystem(): UnitSystem {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // Use the ICU LocaleData API to get the measurement system for this locale
            when (LocaleData.getMeasurementSystem(ULocale.getDefault())) {
                LocaleData.MeasurementSystem.US -> UnitSystem.IMPERIAL
                LocaleData.MeasurementSystem.UK -> UnitSystem.IMPERIAL
                LocaleData.MeasurementSystem.SI -> UnitSystem.METRIC
                else -> UnitSystem.METRIC
            }
        } else {
            // These countries are the primary users of the Imperial system.
            // US: United States
            // UK: United Kingdom
            // MM: Myanmar
            // LR: Liberia
            val imperialCountries = setOf("US", "UK", "MM", "LR")

            if (Locale.getDefault().country in imperialCountries) {
                UnitSystem.IMPERIAL
            } else {
                UnitSystem.METRIC
            }
        }
    }

    /**
     * Resolves the current Application Locale into our [Language] enum.
     */
    private fun resolveLanguage(locale: Locale?): Language {
        if (locale == null) return Language.SYSTEM

        val tag = locale.toLanguageTag()
        return Language.entries.find { it.code.equals(tag, ignoreCase = true) }
            ?: Language.entries.find { it.code.equals(locale.language, ignoreCase = true) }
            ?: Language.SYSTEM
    }

    /**
     * A Flow that emits the new Locale whenever the app's configuration changes.
     */
    private val currentLocale: Flow<Locale?> = application.configurationChanges()
        .map { AppCompatDelegate.getApplicationLocales().get(0) }
        .onStart { emit(AppCompatDelegate.getApplicationLocales().get(0)) }

    /**
     * The user-selected application language.
     *
     * The upstream reads [AppCompatDelegate.getApplicationLocales], which per the official
     * contract must only be called after `Activity.onCreate()`: before any `AppCompatActivity`
     * has attached its delegate (e.g., while [org.librefit.MainApplication] is creating this
     * singleton via `GlobalExceptionHandler`), it resolves no context and returns an empty
     * locale list. For that reason this state is collected lazily (`WhileSubscribed`), so the
     * first read happens once a screen is collecting it — i.e., after an activity exists —
     * and every re-subscription re-reads fresh. Do not read `value` without an active
     * collector.
     */
    val language: StateFlow<Language> = currentLocale
        .map { resolveLanguage(it) }
        .stateIn(
            scope = applicationScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = Language.SYSTEM
        )

    suspend fun saveThemeMode(mode: ThemeMode) {
        dataStore.edit { preferences -> preferences[THEME_MODE_KEY] = mode.value }
    }

    suspend fun saveMaterialMode(isEnabled: Boolean) {
        dataStore.edit { preferences -> preferences[MATERIAL_MODE_KEY] = isEnabled }
    }

    suspend fun saveWorkoutScreenOn(isOn: Boolean) {
        dataStore.edit { preferences -> preferences[KEEP_ON_WORKOUT_SCREEN_KEY] = isOn }
    }

    suspend fun saveRequestPermissionsNextTime(shouldAsk: Boolean) {
        dataStore.edit { preferences -> preferences[REQUEST_PERMISSIONS_NEXT_TIME_KEY] = shouldAsk }
    }

    fun saveLanguage(language: Language) {
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(language.code))
    }

    suspend fun saveRestTimerSoundOn(isOn: Boolean) {
        dataStore.edit { preferences -> preferences[REST_TIMER_SOUND_KEY] = isOn }
    }

    suspend fun saveShowWelcomeScreen(show: Boolean) {
        dataStore.edit { preferences -> preferences[SHOW_WELCOME_SCREEN_KEY] = show }
    }

    suspend fun saveIsSupporter(isSupporter: Boolean) {
        dataStore.edit { preferences -> preferences[IS_SUPPORTER_KEY] = isSupporter }
    }

    suspend fun savePastVersionCode(versionCode: Long) {
        dataStore.edit { preferences -> preferences[PAST_VERSION_CODE_KEY] = versionCode }
    }

    suspend fun saveIsWorkoutHeaderSticky(isSticky: Boolean) {
        dataStore.edit { preferences -> preferences[IS_WORKOUT_HEADER_STICKY_KEY] = isSticky }
    }

    suspend fun saveHealthConnectSyncOn(isOn: Boolean) {
        dataStore.edit { preferences -> preferences[HEALTH_CONNECT_SYNC_KEY] = isOn }
    }

    /** Saves the folder of the automatic backups, or turns them off with `null` */
    suspend fun saveAutoBackupFolder(folderUri: String?) {
        dataStore.edit { preferences ->
            if (folderUri == null) {
                preferences.remove(AUTO_BACKUP_FOLDER_KEY)
            } else {
                preferences[AUTO_BACKUP_FOLDER_KEY] = folderUri
            }
            preferences.remove(AUTO_BACKUP_FAILED_KEY)
        }
    }

    /** Records how the last automatic backup went, with [time] in epoch milliseconds */
    suspend fun saveAutoBackupResult(succeeded: Boolean, time: Long) {
        dataStore.edit { preferences ->
            if (succeeded) preferences[LAST_AUTO_BACKUP_KEY] = time
            preferences[AUTO_BACKUP_FAILED_KEY] = !succeeded
        }
    }

    suspend fun savePebbleSyncOn(isOn: Boolean) {
        dataStore.edit { preferences -> preferences[PEBBLE_SYNC_KEY] = isOn }
    }

    suspend fun saveShowLibrary(show: Boolean) {
        dataStore.edit { preferences -> preferences[SHOW_LIBRARY_KEY] = show }
    }

    suspend fun saveUseScrollWheelForInput(useScroll: Boolean) {
        dataStore.edit { preferences -> preferences[USE_SCROLL_WHEEL_FOR_INPUT_KEY] = useScroll }
    }

    suspend fun saveShowExercisesImages(show: Boolean) {
        dataStore.edit { preferences ->
            preferences[SHOW_EXERCISES_IMAGES_KEY] = show
        }
    }

    suspend fun saveDismissScrollWheelInputAutomatically(dismissAutomatically: Boolean) {
        dataStore.edit { preferences ->
            preferences[DISMISS_SCROLL_WHELL_INPUT_AUTOMATICALLY] = dismissAutomatically
        }
    }

    suspend fun saveUnitSystem(system: UnitSystem) {
        dataStore.edit { preferences -> preferences[UNIT_SYSTEM_KEY] = system.name }
    }

    suspend fun saveDefaultBarWeight(value: Double) {
        dataStore.edit { preferences -> preferences[DEFAULT_BAR_WEIGHT_KEY] = value }
    }

    suspend fun saveRoutineUpdateMode(mode: RoutineUpdateMode) {
        dataStore.edit { preferences -> preferences[ROUTINE_UPDATE_MODE_KEY] = mode.name }
    }
}
