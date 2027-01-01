/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 * Copyright (c) 2024-2026. The LibreFit Contributors
 *
 * LibreFit is subject to additional terms covering author attribution and trademark usage;
 * see the ADDITIONAL_TERMS.md and TRADEMARK_POLICY.md files in the project root.
 */

package org.librefit.ui.screens.settings

import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.librefit.R
import org.librefit.helpers.HealthConnectSync
import org.librefit.helpers.LiveUpdates
import org.librefit.enums.userPreferences.DialogPreference
import org.librefit.enums.userPreferences.Language
import org.librefit.enums.userPreferences.RoutineUpdateMode
import org.librefit.enums.userPreferences.ThemeMode
import org.librefit.enums.userPreferences.UnitSystem
import org.librefit.ui.components.HeadlineText
import org.librefit.ui.components.LibreFitLazyColumn
import org.librefit.ui.components.LibreFitScaffold
import org.librefit.ui.components.dialogs.ConfirmDialog
import org.librefit.ui.components.dialogs.PreferenceDialog
import org.librefit.ui.theme.LibreFitTheme
import org.librefit.util.Formatter
import kotlin.random.Random

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun SettingsScreen(
    onNavigateBack: () -> Unit,
    onNavigateToSupportScreen: () -> Unit,
    viewModel: SettingsScreenViewModel = koinViewModel()
) {
    val routineUpdateMode by viewModel.routineUpdateMode.collectAsStateWithLifecycle()

    val unitSystem by viewModel.unitSystem.collectAsStateWithLifecycle()

    val selectedLanguage by viewModel.language.collectAsStateWithLifecycle()

    val selectedTheme by viewModel.themeMode.collectAsStateWithLifecycle()

    val keepWorkoutScreenOn by viewModel.keepScreenOn.collectAsStateWithLifecycle()

    val materialModeOn by viewModel.materialMode.collectAsStateWithLifecycle()

    val restTimerSoundOn by viewModel.restTimerSoundOn.collectAsStateWithLifecycle()

    val pebbleSyncOn by viewModel.pebbleSyncOn.collectAsStateWithLifecycle()

    val preferences by viewModel.preferences.collectAsStateWithLifecycle()

    val currentPreference by viewModel.currentPreference.collectAsStateWithLifecycle()

    val isSupporter by viewModel.isSupporter.collectAsStateWithLifecycle()

    val isWorkoutHeaderSticky by viewModel.isWorkoutHeaderSticky.collectAsStateWithLifecycle()

    val useScrollWheelForInput by viewModel.useScrollWheelForInput.collectAsStateWithLifecycle()

    val showLibrary by viewModel.showLibrary.collectAsStateWithLifecycle()

    val healthConnectSyncOn by viewModel.healthConnectSyncOn.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val healthConnectUnavailableMessage = stringResource(R.string.health_connect_unavailable)
    val healthConnectPermissionLauncher = rememberLauncherForActivityResult(
        PermissionController.createRequestPermissionResultContract()
    ) { granted ->
        viewModel.enableHealthConnectSync(granted)
    }

    val onHealthConnectSyncClick: () -> Unit = {
        if (healthConnectSyncOn) {
            viewModel.disableHealthConnectSync()
        } else {
            when (viewModel.healthConnectAvailability()) {
                HealthConnectSync.Availability.AVAILABLE -> coroutineScope.launch {
                    if (viewModel.hasHealthConnectPermissions()) {
                        viewModel.enableHealthConnectSync(HealthConnectSync.PERMISSIONS)
                    } else {
                        healthConnectPermissionLauncher.launch(HealthConnectSync.PERMISSIONS)
                    }
                }

                HealthConnectSync.Availability.UPDATE_REQUIRED ->
                    viewModel.openHealthConnectInStore(context)

                HealthConnectSync.Availability.UNAVAILABLE ->
                    Toast.makeText(context, healthConnectUnavailableMessage, Toast.LENGTH_LONG).show()
            }
        }
    }

    val showExercisesImages by viewModel.showExercisesImages.collectAsStateWithLifecycle()

    val dismissScrollWheelInputAutomatically by viewModel.dismissScrollWheelInputAutomatically.collectAsStateWithLifecycle()

    preferences?.let {
        PreferenceDialog(
            currentPreference = currentPreference,
            preferences = it,
            updatePreference = viewModel::updateDialogPreference,
        ) {
            viewModel.updatePreferences(null)
        }

    }


    var showConfirmDialogDisplayExerciseImages by rememberSaveable { mutableStateOf(false) }


    if (showConfirmDialogDisplayExerciseImages) {
        ConfirmDialog(
            title = stringResource(R.string.show_images),
            text = stringResource(R.string.ai_images_warning),
            confirmText = stringResource(R.string.show),
            onConfirm = {
                viewModel.saveShowExercisesImages(true)

                showConfirmDialogDisplayExerciseImages = false
            },
            onDismiss = {
                showConfirmDialogDisplayExerciseImages = false
            }
        )
    }

    SettingsScreenContent(
        onNavigateBack = onNavigateBack,
        onNavigateToSupportScreen = onNavigateToSupportScreen,
        selectedTheme = selectedTheme,
        materialModeOn = materialModeOn,
        selectedLanguage = selectedLanguage,
        keepWorkoutScreenOn = keepWorkoutScreenOn,
        restTimerSoundOn = restTimerSoundOn,
        pebbleSyncOn = pebbleSyncOn,
        isSupporter = isSupporter,
        useScrollWheelForInput = useScrollWheelForInput,
        showExercisesImages = showExercisesImages,
        isWorkoutHeaderSticky = isWorkoutHeaderSticky,
        showLibrary = showLibrary,
        healthConnectSyncOn = healthConnectSyncOn,
        onHealthConnectSyncClick = onHealthConnectSyncClick,
        dismissScrollWheelInputAutomatically = dismissScrollWheelInputAutomatically,
        unitSystem = unitSystem,
        routineUpdateMode = routineUpdateMode,
        updatePreferences = viewModel::updatePreferences,
        onMaterialModeChange = viewModel::saveMaterialMode,
        onKeepWorkoutScreenOnChange = viewModel::saveWorkoutScreenOn,
        onRestTimerSoundOnChange = viewModel::saveRestTimerSoundOn,
        onPebbleSyncOnChange = viewModel::savePebbleSyncOn,
        onIsWorkoutHeaderStickyChange = viewModel::saveIsWorkoutHeaderSticky,
        onShowLibraryChange = viewModel::saveShowLibrary,
        onUseScrollWheelForInputChange = viewModel::saveUseScrollWheelForInput,
        onShowExercisesImagesChange = viewModel::saveShowExercisesImages,
        showConfirmDialogShowExerciseImages = {
            showConfirmDialogDisplayExerciseImages = true
        },
        onDismissScrollWhellInputAutomaticallyChange = viewModel::saveDismissScrollWheelInputAutomatically,
        backupSettings = rememberBackupSettingsState()
    )
}


@Composable
private fun SettingsScreenContent(
    onNavigateBack: () -> Unit,
    onNavigateToSupportScreen: () -> Unit,
    selectedTheme: ThemeMode,
    materialModeOn: Boolean,
    selectedLanguage: Language,
    keepWorkoutScreenOn: Boolean,
    restTimerSoundOn: Boolean,
    pebbleSyncOn: Boolean,
    isSupporter: Boolean,
    isWorkoutHeaderSticky: Boolean,
    showLibrary: Boolean,
    healthConnectSyncOn: Boolean,
    onHealthConnectSyncClick: () -> Unit,
    useScrollWheelForInput: Boolean,
    showExercisesImages: Boolean?,
    dismissScrollWheelInputAutomatically: Boolean,
    unitSystem: UnitSystem,
    routineUpdateMode: RoutineUpdateMode,
    updatePreferences: (List<DialogPreference>) -> Unit,
    onMaterialModeChange: (Boolean) -> Unit,
    onKeepWorkoutScreenOnChange: (Boolean) -> Unit,
    onRestTimerSoundOnChange: (Boolean) -> Unit,
    onPebbleSyncOnChange: (Boolean) -> Unit,
    onIsWorkoutHeaderStickyChange: (Boolean) -> Unit,
    onShowLibraryChange: (Boolean) -> Unit,
    onUseScrollWheelForInputChange: (Boolean) -> Unit,
    onShowExercisesImagesChange: (Boolean) -> Unit,
    showConfirmDialogShowExerciseImages: () -> Unit,
    onDismissScrollWhellInputAutomaticallyChange: (Boolean) -> Unit,
    backupSettings: BackupSettingsState? = null,
) {
    LibreFitScaffold(
        title = AnnotatedString(stringResource(id = R.string.settings)),
        navigateBack = onNavigateBack
    ) { innerPadding ->
        LibreFitLazyColumn(innerPadding = innerPadding) {
            item { HeadlineText(text = stringResource(id = R.string.appearance)) }

            item {
                SettingItem(
                    onClick = { updatePreferences(ThemeMode.entries) },
                    icon = painterResource(R.drawable.ic_dark_mode),
                    settingName = stringResource(id = R.string.theme),
                    settingDesc = stringResource(
                        id = Formatter.preferenceToStringId(selectedTheme)
                    )
                )
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                item {
                    SettingItem(
                        onClick = {
                            if (isSupporter) {
                                onMaterialModeChange(!materialModeOn)
                            } else {
                                onNavigateToSupportScreen()
                            }
                        },
                        icon = painterResource(R.drawable.ic_material),
                        settingName = stringResource(id = R.string.material_you),
                        settingDesc = stringResource(
                            id = if (materialModeOn) R.string.dynamic_color_enabled else R.string.dynamic_color_disabled
                        ),
                        isChecked = materialModeOn
                    )
                }
            }


            item {
                SettingItem(
                    isChecked = showLibrary,
                    onClick = { onShowLibraryChange(!showLibrary) },
                    icon = painterResource(R.drawable.ic_library),
                    settingName = stringResource(R.string.show_library),
                    settingDesc = stringResource(if (showLibrary) R.string.show_library_desc else R.string.hide_library_desc)
                )
            }

            item { HeadlineText(text = stringResource(id = R.string.settings_location)) }

            item {
                SettingItem(
                    onClick = { updatePreferences(Language.entries) },
                    icon = painterResource(R.drawable.ic_translate),
                    settingName = stringResource(id = R.string.language),
                    settingDesc = stringResource(
                        id = Formatter.preferenceToStringId(selectedLanguage)
                    )
                )
            }

            item {
                SettingItem(
                    onClick = { updatePreferences(UnitSystem.entries) },
                    icon = painterResource(R.drawable.ic_weight),
                    settingName = stringResource(id = R.string.unit_system),
                    settingDesc = stringResource(
                        id = Formatter.preferenceToStringId(unitSystem)
                    )
                )
            }

            item { HeadlineText(text = stringResource(id = R.string.settings_general)) }

            item {
                SettingItem(
                    onClick = { onKeepWorkoutScreenOnChange(!keepWorkoutScreenOn) },
                    icon = painterResource(R.drawable.ic_keep),
                    settingName = stringResource(id = R.string.keep_screen_on),
                    settingDesc = stringResource(
                        id = if (keepWorkoutScreenOn) R.string.screen_on_desc else R.string.screen_off_desc
                    ),
                    isChecked = keepWorkoutScreenOn
                )
            }

            item {
                SettingItem(
                    onClick = { onRestTimerSoundOnChange(!restTimerSoundOn) },
                    icon = painterResource(R.drawable.ic_notification_sound),
                    settingName = stringResource(id = R.string.rest_timer_sound),
                    settingDesc = stringResource(
                        id = if (restTimerSoundOn) R.string.rest_timer_sound_on_desc else R.string.rest_timer_sound_off_desc
                    ),
                    isChecked = restTimerSoundOn
                )
            }

            item {
                SettingItem(
                    onClick = { onPebbleSyncOnChange(!pebbleSyncOn) },
                    icon = painterResource(R.drawable.ic_watch),
                    settingName = stringResource(id = R.string.pebble_sync),
                    settingDesc = stringResource(
                        id = if (pebbleSyncOn) R.string.pebble_sync_on_desc else R.string.pebble_sync_off_desc
                    ),
                    isChecked = pebbleSyncOn
                )
            }

            item {
                SettingItem(
                    isChecked = healthConnectSyncOn,
                    onClick = onHealthConnectSyncClick,
                    icon = painterResource(R.drawable.ic_favorite),
                    settingName = stringResource(R.string.health_connect),
                    settingDesc = stringResource(
                        if (healthConnectSyncOn) R.string.health_connect_on_desc else R.string.health_connect_off_desc
                    )
                )
            }

            if (LiveUpdates.isSupported) {
                item { LiveUpdatesSettingItem() }
            }

            item {
                SettingItem(
                    isChecked = isWorkoutHeaderSticky,
                    onClick = { onIsWorkoutHeaderStickyChange(!isWorkoutHeaderSticky) },
                    icon = painterResource(R.drawable.ic_sticker),
                    settingDesc = stringResource(if (isWorkoutHeaderSticky) R.string.stick_status_bar_desc else R.string.not_stick_status_bar_desc),
                    settingName = stringResource(R.string.stick_status_bar)
                )
            }

            item {
                SettingItem(
                    isChecked = showExercisesImages == true,
                    onClick = {
                        if (showExercisesImages != null) {
                            onShowExercisesImagesChange(!showExercisesImages)
                        } else {
                            showConfirmDialogShowExerciseImages()
                        }
                    },
                    icon = painterResource(R.drawable.ic_image),
                    settingName = stringResource(R.string.show_images),
                    settingDesc = stringResource(if (showExercisesImages == true) R.string.show_images_desc else R.string.hide_images_desc)
                )
            }

            item {
                SettingItem(
                    onClick = { updatePreferences(RoutineUpdateMode.entries) },
                    icon = painterResource(R.drawable.ic_refresh),
                    settingName = stringResource(id = R.string.update_routine_after_workout),
                    settingDesc = stringResource(
                        id = Formatter.preferenceToStringId(routineUpdateMode)
                    )
                )
            }

            item {
                SettingItem(
                    isChecked = useScrollWheelForInput,
                    onClick = { onUseScrollWheelForInputChange(!useScrollWheelForInput) },
                    icon = painterResource(R.drawable.ic_scroll_vertical),
                    settingDesc = stringResource(if (useScrollWheelForInput) R.string.use_scroll_wheel_for_input_desc else R.string.not_use_scroll_wheel_for_input_desc),
                    settingName = stringResource(R.string.use_scroll_wheel_for_input)
                )
            }


            item {
                AnimatedVisibility(
                    visible = useScrollWheelForInput,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    SettingItem(
                        isChecked = dismissScrollWheelInputAutomatically,
                        onClick = { onDismissScrollWhellInputAutomaticallyChange(!dismissScrollWheelInputAutomatically) },
                        icon = painterResource(R.drawable.ic_bottom_panel_close),
                        settingDesc = stringResource(if (dismissScrollWheelInputAutomatically) R.string.dismiss_scroll_wheel_automatically_desc else R.string.dismiss_scroll_wheel_manually_desc),
                        settingName = stringResource(R.string.dismiss_scroll_wheel_automatically)
                    )
                }
            }

            backupSettings?.let { backupSettingItems(it) }
        }
    }
}

/**
 * Shows whether the workout notification can be a Live Update, and opens the system setting that
 * controls it. The state is read again whenever the screen comes back from that setting.
 */
@Composable
private fun LiveUpdatesSettingItem() {
    val context = LocalContext.current
    var canPost by remember { mutableStateOf(LiveUpdates.canPost(context)) }

    LifecycleResumeEffect(Unit) {
        canPost = LiveUpdates.canPost(context)
        onPauseOrDispose { }
    }

    SettingItem(
        onClick = { LiveUpdates.openSettings(context) },
        icon = painterResource(R.drawable.ic_timer),
        settingName = stringResource(R.string.live_updates),
        settingDesc = stringResource(
            if (canPost) R.string.live_updates_on_desc else R.string.live_updates_off_desc
        ),
        isChecked = canPost
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SettingItem(
    onClick: () -> Unit,
    icon: Painter,
    settingName: String,
    settingDesc: String,
    isChecked: Boolean? = null
) {
    val haptic = LocalHapticFeedback.current

    Button(
        modifier = Modifier.animateContentSize(),
        onClick = {
            haptic.performHapticFeedback(
                hapticFeedbackType = isChecked?.let {
                    if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff
                } ?: HapticFeedbackType.ContextClick
            )
            onClick()
        },
        shapes = ButtonDefaults.shapes(),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        contentPadding = ButtonDefaults.ContentPadding
    ) {
        Row(
            modifier = Modifier
                .padding(end = 10.dp)
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.Start,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = icon,
                contentDescription = null,
                modifier = Modifier.padding(start = 5.dp, end = 20.dp)
            )
            Column {
                Text(
                    text = settingName,
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = settingDesc,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        isChecked?.let {
            Switch(
                checked = it,
                onCheckedChange = null
            )
        }
    }
}


@OptIn(ExperimentalSharedTransitionApi::class)
@Preview
@Composable
fun SettingsScreenPreview() {
    var materialModeOn by remember { mutableStateOf(Random.nextBoolean()) }
    var keepWorkoutScreenOn by remember { mutableStateOf(Random.nextBoolean()) }
    var restTimerSoundOn by remember { mutableStateOf(Random.nextBoolean()) }
    var pebbleSyncOn by remember { mutableStateOf(Random.nextBoolean()) }
    var isWorkoutHeaderSticky by remember { mutableStateOf(Random.nextBoolean()) }
    var showLibrary by remember { mutableStateOf(Random.nextBoolean()) }
    var dismissScrollWheelInputAutomatically by remember { mutableStateOf(Random.nextBoolean()) }
    var useScrollWheelForInput by remember { mutableStateOf(Random.nextBoolean()) }
    var displayExercisesImages by remember { mutableStateOf(Random.nextBoolean()) }

    val theme = ThemeMode.entries.random()

    LibreFitTheme(dynamicColor = materialModeOn, themeMode = theme) {
        SettingsScreenContent(
            onNavigateBack = {},
            onNavigateToSupportScreen = {},
            selectedTheme = theme,
            materialModeOn = materialModeOn,
            selectedLanguage = Language.SYSTEM,
            keepWorkoutScreenOn = keepWorkoutScreenOn,
            restTimerSoundOn = restTimerSoundOn,
            pebbleSyncOn = pebbleSyncOn,
            updatePreferences = {},
            isSupporter = Random.nextBoolean(),
            isWorkoutHeaderSticky = isWorkoutHeaderSticky,
            showLibrary = showLibrary,
            healthConnectSyncOn = false,
            onHealthConnectSyncClick = {},
            useScrollWheelForInput = useScrollWheelForInput,
            showExercisesImages = displayExercisesImages,
            dismissScrollWheelInputAutomatically = dismissScrollWheelInputAutomatically,
            unitSystem = UnitSystem.entries.random(),
            routineUpdateMode = RoutineUpdateMode.entries.random(),
            onMaterialModeChange = { materialModeOn = it },
            onKeepWorkoutScreenOnChange = { keepWorkoutScreenOn = it },
            onRestTimerSoundOnChange = { restTimerSoundOn = it },
            onPebbleSyncOnChange = { pebbleSyncOn = it },
            onIsWorkoutHeaderStickyChange = { isWorkoutHeaderSticky = it },
            onShowLibraryChange = { showLibrary = it },
            onUseScrollWheelForInputChange = { useScrollWheelForInput = it },
            onShowExercisesImagesChange = { displayExercisesImages = it },
            showConfirmDialogShowExerciseImages = {},
            onDismissScrollWhellInputAutomaticallyChange = {
                dismissScrollWheelInputAutomatically = it
            }
        )
    }
}
