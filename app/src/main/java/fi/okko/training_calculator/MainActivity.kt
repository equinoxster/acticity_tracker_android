package fi.okko.training_calculator

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.foundation.clickable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import fi.okko.training_calculator.data.RegimeSlotKind
import fi.okko.training_calculator.hiit.HiitSessionHolder
import fi.okko.training_calculator.history.HistoryScreen
import fi.okko.training_calculator.history.HistoryViewModel
import fi.okko.training_calculator.moves.MoveEditor
import fi.okko.training_calculator.moves.MoveManagementScreen
import fi.okko.training_calculator.moves.MovesViewModel
import fi.okko.training_calculator.navigation.Route
import fi.okko.training_calculator.photos.PhotosContent
import fi.okko.training_calculator.regime.RegimeCreateScreen
import fi.okko.training_calculator.regime.RegimeScreen
import fi.okko.training_calculator.regime.RegimeViewModel
import fi.okko.training_calculator.settings.SettingsScreen
import fi.okko.training_calculator.settings.SettingsViewModel
import fi.okko.training_calculator.stats.StatsScreen
import fi.okko.training_calculator.stats.StatsViewModel
import fi.okko.training_calculator.ui.theme.Training_calculatorTheme
import fi.okko.training_calculator.workout.TemplateManagementScreen
import fi.okko.training_calculator.workout.WorkoutScreen
import fi.okko.training_calculator.workout.WorkoutViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // The HIIT foreground service posts the phase/countdown notification; ask up
        // front so the grant exists before the first session.
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
                .launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            Training_calculatorTheme {
                TrainingTrackerApp()
            }
        }
    }
}

@Composable
private fun TrainingTrackerApp() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val app = context.applicationContext as TrainingApp
    val factory = remember(app) {
        AppViewModelFactory(
            appContext = app,
            moveRepository = app.moveRepository,
            workoutRepository = app.workoutRepository,
            regimeRepository = app.regimeRepository,
            backupService = app.backupService,
            smbSyncService = app.smbSyncService,
            syncSettingsStore = app.syncSettingsStore,
            settingsDataService = app.settingsDataService,
            restApiSyncService = app.restApiSyncService,
            bodyWeightRepository = app.bodyWeightRepository,
            profileRepository = app.profileRepository,
            bloodPressureRepository = app.bloodPressureRepository,
            bodyGirthRepository = app.bodyGirthRepository,
            displayPrefs = app.displayPrefs,
            runRepository = app.runRepository,
            photoRepository = app.photoRepository,
            photosApiClient = app.photosApiClient,
            photoStorage = app.photoStorage,
            heartRateMonitor = app.heartRateMonitor
        )
    }

    val navController = rememberNavController()
    val navBackStackEntry = navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry.value?.destination?.route

    val workoutViewModel: WorkoutViewModel = viewModel(factory = factory)
    val movesViewModel: MovesViewModel = viewModel(factory = factory)
    val historyViewModel: HistoryViewModel = viewModel(factory = factory)
    val statsViewModel: StatsViewModel = viewModel(factory = factory)
    val settingsViewModel: SettingsViewModel = viewModel(factory = factory)
    val regimeViewModel: RegimeViewModel = viewModel(factory = factory)
    val photosViewModel: fi.okko.training_calculator.photos.PhotosViewModel = viewModel(factory = factory)
    val bodyViewModel: fi.okko.training_calculator.body.BodyViewModel = viewModel(factory = factory)

    LaunchedEffect(workoutViewModel.uiState.completedWorkoutVersion) {
        if (workoutViewModel.uiState.completedWorkoutVersion > 0) {
            historyViewModel.refreshHistory()
            movesViewModel.refreshMoves()
            workoutViewModel.uiState.lastCompletedWorkoutId?.let {
                regimeViewModel.onWorkoutCompleted(it, System.currentTimeMillis())
            }
        }
    }

    LaunchedEffect(workoutViewModel.uiState.completedHiitWorkoutVersion) {
        if (workoutViewModel.uiState.completedHiitWorkoutVersion > 0) {
            statsViewModel.refreshStats()
            historyViewModel.refreshHistory()
            workoutViewModel.uiState.lastCompletedHiitWorkoutId?.let {
                regimeViewModel.onHiitWorkoutCompleted(it, System.currentTimeMillis())
            }
        }
    }

    // Mirror the service-owned HIIT session into the WorkoutViewModel. Lives here, not
    // in WorkoutScreen: a session finishing while another tab is open must still bump
    // completedHiitWorkoutVersion.
    LaunchedEffect(HiitSessionHolder.state) {
        workoutViewModel.onHiitSessionStateChanged(HiitSessionHolder.state)
    }

    // Mirror the service-owned run session the same way.
    LaunchedEffect(fi.okko.training_calculator.run.RunSessionHolder.state) {
        workoutViewModel.onRunSessionStateChanged(fi.okko.training_calculator.run.RunSessionHolder.state)
    }

    LaunchedEffect(workoutViewModel.uiState.completedRunWorkoutVersion) {
        if (workoutViewModel.uiState.completedRunWorkoutVersion > 0) {
            statsViewModel.refreshStats()
            historyViewModel.refreshHistory()
        }
    }

    // Two-way REST sync once per process at launch; skipped while a session is open
    // and silent when the REST API is not configured.
    LaunchedEffect(Unit) {
        settingsViewModel.autoSyncOnLaunch()
        photosViewModel.retryPending()
    }

    // When the regime launches today's workout, start it in the WorkoutViewModel and jump to
    // the tab. The request is consumed before acting so re-runs of this effect after activity
    // recreation (the version counter survives in the ViewModel) are no-ops.
    LaunchedEffect(regimeViewModel.uiState.launchWorkoutVersion) {
        val launch = regimeViewModel.uiState.pendingLaunch
        if (launch != null) {
            regimeViewModel.consumeLaunchRequest()
            if (workoutViewModel.uiState.isAnyWorkoutActive) {
                // The start would be refused (e.g. a recovered interrupted workout is
                // active); cancel the already-armed fulfillment so it cannot bind to a
                // later unrelated workout.
                regimeViewModel.onLaunchBlocked()
            } else {
                when {
                    launch.kind == RegimeSlotKind.HIIT && launch.templateId != null ->
                        workoutViewModel.startHiitWorkoutFromTemplate(launch.templateId)
                    launch.templateId != null ->
                        workoutViewModel.startWorkoutFromTemplate(launch.templateId, launch.lastLoopReference)
                    else -> workoutViewModel.startWorkout()
                }
                navController.navigate(Route.WORKOUT)
            }
        }
    }

    // A discarded workout must not leave the regime's armed fulfillment behind — a later
    // unrelated workout would be matched to the slot and silently advance the regime. The
    // notice is consumed before acting so post-recreation re-runs are no-ops.
    LaunchedEffect(workoutViewModel.uiState.discardedWorkoutVersion) {
        if (workoutViewModel.uiState.hasPendingDiscardNotice) {
            workoutViewModel.consumeDiscardNotice()
            regimeViewModel.onWorkoutDiscarded()
        }
    }

    // Record the freshly-started workout id so completion can be matched to the regime slot.
    LaunchedEffect(workoutViewModel.uiState.activeWorkoutId) {
        workoutViewModel.uiState.activeWorkoutId?.let { regimeViewModel.recordInProgressWorkoutId(it) }
    }
    LaunchedEffect(workoutViewModel.uiState.activeHiitWorkoutId) {
        workoutViewModel.uiState.activeHiitWorkoutId?.let { regimeViewModel.recordInProgressHiitWorkoutId(it) }
    }

    LaunchedEffect(historyViewModel.uiState.templateSavedVersion) {
        if (historyViewModel.uiState.templateSavedVersion > 0) {
            workoutViewModel.refreshTemplates()
        }
    }

    LaunchedEffect(settingsViewModel.uiState.dataReloadVersion) {
        if (settingsViewModel.uiState.dataReloadVersion > 0) {
            // A reset/import may have deleted or replaced the active workout's row;
            // drop the in-memory session before anything can log into it.
            workoutViewModel.validateActiveWorkout()
            movesViewModel.refreshMoves()
            workoutViewModel.refreshMoves()
            workoutViewModel.refreshEntries()
            historyViewModel.refreshHistory()
            statsViewModel.refreshStats()
            workoutViewModel.refreshTemplates()
            workoutViewModel.refreshHiitTemplates()
            regimeViewModel.refresh()
            bodyViewModel.refresh()
        }
    }

    // Hide the top/bottom chrome for a focus mode only while actually ON the workout screen
    // with an active workout (standard, copy, or HIIT). Other destinations keep the chrome:
    // system back pops to the start destination, and without the bottom bar there would be
    // no way to navigate back to the in-progress workout.
    val focusMode = workoutViewModel.uiState.isAnyWorkoutActive && currentRoute == Route.WORKOUT

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            if (!focusMode) {
                AppTopBar(
                    currentRoute = currentRoute,
                    onSettingsClick = {
                        if (currentRoute != Route.SETTINGS) navController.navigateTopLevel(Route.SETTINGS)
                    }
                )
            }
        },
        bottomBar = {
            if (!focusMode) {
                AppBottomBar(navController = navController, currentRoute = currentRoute)
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Route.REGIME,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(start = 16.dp, end = 16.dp, top = 8.dp)
        ) {
            composable(Route.REGIME) {
                LaunchedEffect(Unit) {
                    regimeViewModel.refresh()
                }
                if (regimeViewModel.uiState.isEditorOpen) {
                    RegimeCreateScreen(
                        uiState = regimeViewModel.uiState,
                        onNameChanged = regimeViewModel::onEditorNameChanged,
                        onTotalLoopsChanged = regimeViewModel::onEditorTotalLoopsChanged,
                        onLoopGapChanged = regimeViewModel::onEditorLoopGapChanged,
                        onAddSlot = regimeViewModel::addEditorSlot,
                        onRemoveSlot = regimeViewModel::removeEditorSlot,
                        onMoveSlotUp = regimeViewModel::moveEditorSlotUp,
                        onMoveSlotDown = regimeViewModel::moveEditorSlotDown,
                        onSlotKindChanged = regimeViewModel::onEditorSlotKindChanged,
                        onSlotTemplateChanged = regimeViewModel::onEditorSlotTemplateChanged,
                        onSlotGapChanged = regimeViewModel::onEditorSlotGapChanged,
                        onSave = { regimeViewModel.saveEditor() },
                        onCancel = regimeViewModel::closeEditor,
                        onConfirmOverwrite = { regimeViewModel.saveEditor(overwrite = true) },
                        onDismissOverwrite = regimeViewModel::dismissOverwrite,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    RegimeScreen(
                        onOpenTemplates = { navController.navigateTopLevel(Route.TEMPLATES) },
                        uiState = regimeViewModel.uiState,
                        workoutActive = workoutViewModel.uiState.isAnyWorkoutActive,
                        onOpenWorkout = { mode ->
                            if (!workoutViewModel.uiState.isAnyWorkoutActive) {
                                workoutViewModel.onWorkoutModeChanged(mode)
                            }
                            navController.navigateTopLevel(Route.WORKOUT)
                        },
                        onOpenStartPicker = regimeViewModel::openStartPicker,
                        onStartPickerTemplateChanged = regimeViewModel::onStartPickerTemplateChanged,
                        onStartPickerDateChanged = regimeViewModel::onStartPickerDateChanged,
                        onConfirmStartRegime = regimeViewModel::confirmStartRegime,
                        onDismissStartPicker = regimeViewModel::dismissStartPicker,
                        onOpenEditorCreate = regimeViewModel::openEditorForCreate,
                        onEditRegime = regimeViewModel::openEditorForEdit,
                        onDeleteRegime = regimeViewModel::deleteRegimeTemplate,
                        onStartScheduled = regimeViewModel::startScheduled,
                        onOpenSubstitutePicker = regimeViewModel::openSubstitutePicker,
                        onDismissSubstitutePicker = regimeViewModel::dismissSubstitutePicker,
                        onStartSubstitute = regimeViewModel::startSubstitute,
                        onStartUnguided = regimeViewModel::startUnguided,
                        onRequestEndRegime = regimeViewModel::requestEndRegime,
                        onConfirmEndRegime = regimeViewModel::confirmEndRegime,
                        onDismissEndRegime = regimeViewModel::dismissEndRegime,
                        onClearMessage = regimeViewModel::clearMessage,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            composable(Route.WORKOUT) {
                LaunchedEffect(Unit) {
                    workoutViewModel.refreshMoves()
                    workoutViewModel.refreshTemplates()
                    workoutViewModel.refreshEntries()
                    workoutViewModel.refreshRunTags()
                }
                // Keep the workout draft independent of edits in the Moves tab.
                val editor: MovesViewModel = viewModel(key = "workoutMove", factory = factory)
                LaunchedEffect(editor.uiState.moveCreatedVersion) {
                    val name = editor.uiState.createdMoveName ?: return@LaunchedEffect
                    workoutViewModel.refreshMoves(createdMoveName = name)
                    movesViewModel.refreshMoves()
                    editor.consumeCreatedMove()
                }
                if (editor.uiState.isEditorVisible) {
                    Dialog(
                        onDismissRequest = editor::cancelEditing,
                        properties = DialogProperties(usePlatformDefaultWidth = false)
                    ) {
                        Surface(
                            modifier = Modifier.widthIn(max = 520.dp).padding(12.dp),
                            shape = MaterialTheme.shapes.extraLarge
                        ) {
                            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                                Text("Create new move", style = MaterialTheme.typography.titleLarge)
                                val workout = workoutViewModel.uiState
                                if (workout.isCopyModeActive) {
                                    val planned = workout.remainingTemplateEntries.first()
                                    Text(
                                        "This saves the move to Moves and replaces ${planned.moveName} " +
                                            "for its remaining sets. Logged sets stay unchanged.",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                                MoveEditor(
                                    uiState = editor.uiState,
                                    onInputNameChange = editor::onInputNameChange,
                                    onInputVideoChange = editor::onInputVideoChange,
                                    onInputWeightNoteChange = editor::onInputWeightNoteChange,
                                    onHeightChange = editor::onHeightChange,
                                    onGroupChange = editor::onGroupChange,
                                    onLateralityChange = editor::onLateralityChange,
                                    onTrackingModeChange = editor::onTrackingModeChange,
                                    onSave = editor::saveMove,
                                    onCancelEdit = editor::cancelEditing
                                )
                            }
                        }
                    }
                }
                WorkoutScreen(
                    onOpenTemplates = { navController.navigateTopLevel(Route.TEMPLATES) },
                    onCreateMove = editor::showCreateEditor,
                    uiState = workoutViewModel.uiState,
                    onWorkoutModeChanged = workoutViewModel::onWorkoutModeChanged,
                    onSelectMove = workoutViewModel::onSelectMove,
                    onSelectSide = workoutViewModel::onSelectSide,
                    onRepsChanged = workoutViewModel::onRepsChanged,
                    onWeightChanged = workoutViewModel::onWeightChanged,
                    onDurationChanged = workoutViewModel::onDurationChanged,
                    onStartMoveTimer = workoutViewModel::startMoveTimer,
                    onStopMoveTimer = workoutViewModel::stopMoveTimer,
                    onResetMoveTimer = workoutViewModel::resetMoveTimer,
                    onStartWorkout = workoutViewModel::startWorkout,
                    onStartWorkoutFromTemplate = workoutViewModel::startWorkoutFromTemplate,
                    onSelectHiitTemplate = workoutViewModel::onSelectHiitTemplate,
                    onStartHiitWorkoutFromTemplate = workoutViewModel::startHiitWorkoutFromTemplate,
                    onAddSet = workoutViewModel::addSetEntry,
                    onSkipSet = workoutViewModel::skipCurrentSetInCopyMode,
                    onSkipMove = workoutViewModel::skipCurrentMoveInCopyMode,
                    onOpenSubstituteMovePicker = workoutViewModel::openSubstituteMovePicker,
                    onDismissSubstituteMovePicker = workoutViewModel::dismissSubstituteMovePicker,
                    onSubstituteMove = workoutViewModel::substituteCurrentMove,
                    onConfirmRegimeSubstitutions = workoutViewModel::confirmRegimeSubstitutions,
                    onDismissRegimeSubstitutionPrompt = workoutViewModel::dismissRegimeSubstitutionPrompt,
                    onEndWorkout = workoutViewModel::endWorkout,
                    onDiscardWorkout = workoutViewModel::discardWorkout,
                    onAddExtraSet = workoutViewModel::addExtraSetInCopyMode,
                    onRequestMoreWeight = workoutViewModel::requestMoreWeightForCurrentMove,
                    onPendingRegimeWeightInputChanged = workoutViewModel::onPendingRegimeWeightInputChanged,
                    onConfirmPendingRegimeWeight = workoutViewModel::confirmPendingRegimeWeightPrompt,
                    onDismissPendingRegimeWeight = workoutViewModel::dismissPendingRegimeWeightPrompt,
                    onRunTypeChanged = workoutViewModel::onRunTypeChanged,
                    onRunTagChanged = workoutViewModel::onRunTagChanged,
                    onStartRun = workoutViewModel::startRun,
                    onRunPermissionDenied = workoutViewModel::onRunPermissionDenied,
                    onPauseRun = workoutViewModel::pauseRun,
                    onResumeRun = workoutViewModel::resumeRun,
                    onFinishRun = workoutViewModel::finishRun,
                    onDiscardRun = workoutViewModel::discardRun,
                    onDismissRunSummary = workoutViewModel::dismissRunSummary,
                    onDismissRunLoadingError = workoutViewModel::dismissRunLoadingError,
                    onUpdateRunTag = workoutViewModel::updateCompletedRunTag,
                    onSaveTreadmillDistance = workoutViewModel::saveTreadmillDistance,
                    modifier = Modifier.fillMaxSize()
                )
            }

            composable(Route.TEMPLATES) {
                LaunchedEffect(Unit) {
                    workoutViewModel.refreshMoves()
                    workoutViewModel.refreshTemplates()
                }
                TemplateManagementScreen(
                    uiState = workoutViewModel.uiState,
                    onWorkoutModeChanged = workoutViewModel::onWorkoutModeChanged,
                    onTemplateNameChanged = workoutViewModel::onTemplateNameChanged,
                    onSelectTemplate = workoutViewModel::onSelectTemplate,
                    onCopySelectedTemplate = workoutViewModel::copySelectedTemplate,
                    onDeleteSelectedTemplate = workoutViewModel::deleteSelectedTemplate,
                    onOpenTemplateEditorCreate = workoutViewModel::openTemplateEditorForCreate,
                    onOpenTemplateEditorEdit = {
                        workoutViewModel.uiState.selectedTemplateId?.let(workoutViewModel::openTemplateEditorForEdit)
                    },
                    onCloseTemplateEditor = workoutViewModel::closeTemplateEditor,
                    onAddTemplateDraftEntry = workoutViewModel::addTemplateDraftEntry,
                    onDuplicateTemplateDraftEntry = workoutViewModel::duplicateTemplateDraftEntry,
                    onRemoveTemplateDraftEntry = workoutViewModel::removeTemplateDraftEntry,
                    onMoveTemplateDraftEntryUp = workoutViewModel::moveTemplateDraftEntryUp,
                    onMoveTemplateDraftEntryDown = workoutViewModel::moveTemplateDraftEntryDown,
                    onTemplateDraftMoveChanged = workoutViewModel::onTemplateDraftMoveChanged,
                    onTemplateDraftRepsChanged = workoutViewModel::onTemplateDraftRepsChanged,
                    onTemplateDraftWeightChanged = workoutViewModel::onTemplateDraftWeightChanged,
                    onTemplateDraftDurationChanged = workoutViewModel::onTemplateDraftDurationChanged,
                    onSaveTemplateFromEditor = workoutViewModel::saveTemplateFromEditor,
                    onConfirmTemplateOverwrite = { workoutViewModel.saveTemplateFromEditor(overwriteOnConflict = true) },
                    onDismissTemplateOverwrite = workoutViewModel::dismissTemplateOverwritePrompt,
                    onHiitTemplateNameChanged = workoutViewModel::onHiitTemplateNameChanged,
                    onSelectHiitTemplate = workoutViewModel::onSelectHiitTemplate,
                    onCopySelectedHiitTemplate = workoutViewModel::copySelectedHiitTemplate,
                    onDeleteSelectedHiitTemplate = workoutViewModel::deleteSelectedHiitTemplate,
                    onOpenHiitTemplateEditorCreate = workoutViewModel::openHiitTemplateEditorForCreate,
                    onOpenHiitTemplateEditorEdit = {
                        workoutViewModel.uiState.selectedHiitTemplateId?.let(workoutViewModel::openHiitTemplateEditorForEdit)
                    },
                    onCloseHiitTemplateEditor = workoutViewModel::closeHiitTemplateEditor,
                    onAddHiitTemplateDraftRound = workoutViewModel::addHiitTemplateDraftRound,
                    onCopyPreviousHiitTemplateRound = workoutViewModel::copyPreviousHiitTemplateRound,
                    onRemoveHiitTemplateDraftRound = workoutViewModel::removeHiitTemplateDraftRound,
                    onHiitTemplateDraftMoveChanged = workoutViewModel::onHiitTemplateDraftMoveChanged,
                    onHiitTemplateDraftActivityChanged = workoutViewModel::onHiitTemplateDraftActivityChanged,
                    onHiitTemplateDraftRestChanged = workoutViewModel::onHiitTemplateDraftRestChanged,
                    onHiitWarmupSecondsChanged = workoutViewModel::onHiitWarmupSecondsChanged,
                    onHiitCooldownSecondsChanged = workoutViewModel::onHiitCooldownSecondsChanged,
                    onHiitEndRounds = workoutViewModel::onHiitEndRounds,
                    onSaveHiitTemplateFromEditor = workoutViewModel::saveHiitTemplateFromEditor,
                    onConfirmHiitTemplateOverwrite = { workoutViewModel.saveHiitTemplateFromEditor(overwriteOnConflict = true) },
                    onDismissHiitTemplateOverwrite = workoutViewModel::dismissHiitTemplateOverwritePrompt,
                    modifier = Modifier.fillMaxSize()
                )
            }

            composable(Route.MOVES) {
                LaunchedEffect(Unit) {
                    movesViewModel.refreshMoves()
                }
                MoveManagementScreen(
                    uiState = movesViewModel.uiState,
                    onInputNameChange = movesViewModel::onInputNameChange,
                    onInputVideoChange = movesViewModel::onInputVideoChange,
                    onInputWeightNoteChange = movesViewModel::onInputWeightNoteChange,
                    onFilterTextChange = movesViewModel::onFilterTextChange,
                    onHeightChange = movesViewModel::onHeightChange,
                    onGroupChange = movesViewModel::onGroupChange,
                    onLateralityChange = movesViewModel::onLateralityChange,
                    onTrackingModeChange = movesViewModel::onTrackingModeChange,
                    onShowCreateEditor = movesViewModel::showCreateEditor,
                    onToggleShowDisabled = movesViewModel::toggleShowDisabled,
                    onEdit = movesViewModel::startEditing,
                    onSave = movesViewModel::saveMove,
                    onCancelEdit = movesViewModel::cancelEditing,
                    onDelete = movesViewModel::requestDelete,
                    onDisableEnable = movesViewModel::toggleMoveEnabled,
                    onDismissUsedMoveDialog = movesViewModel::dismissUsedMoveDialog,
                    onConfirmDisableUsedMove = movesViewModel::confirmDisableUsedMove,
                    onConfirmLateralitySwitch = movesViewModel::confirmLateralitySwitch,
                    onDismissLateralitySwitch = movesViewModel::dismissLateralitySwitch,
                    modifier = Modifier.fillMaxSize()
                )
            }

            composable(Route.HISTORY) {
                LaunchedEffect(Unit) {
                    historyViewModel.refreshHistory()
                }
                HistoryScreen(
                    uiState = historyViewModel.uiState,
                    onPreviousMonth = historyViewModel::showPreviousMonth,
                    onNextMonth = historyViewModel::showNextMonth,
                    onToggleExpand = historyViewModel::toggleExpand,
                    onRefresh = historyViewModel::refreshHistory,
                    onRequestDelete = historyViewModel::requestDelete,
                    onCopyWorkout = { workoutId ->
                        workoutViewModel.startWorkoutFromHistory(workoutId)
                        navController.navigate(Route.WORKOUT)
                    },
                    onRequestSaveTemplate = historyViewModel::requestSaveWorkoutAsTemplate,
                    onToggleHiitExpand = historyViewModel::toggleHiitExpand,
                    onTemplateNameChanged = historyViewModel::onSaveTemplateNameChanged,
                    onCancelSaveTemplate = historyViewModel::cancelSaveWorkoutAsTemplate,
                    onConfirmSaveTemplate = historyViewModel::confirmSaveWorkoutAsTemplate,
                    onCancelDelete = historyViewModel::cancelDelete,
                    onConfirmDelete = historyViewModel::confirmDelete,
                    onRequestEdit = historyViewModel::requestEdit,
                    onEditEntryRepsChanged = historyViewModel::onEditEntryRepsChanged,
                    onEditEntryWeightChanged = historyViewModel::onEditEntryWeightChanged,
                    onEditEntryDurationChanged = historyViewModel::onEditEntryDurationChanged,
                    onEditEntryToggleDelete = historyViewModel::onEditEntryToggleDelete,
                    onCancelEdit = historyViewModel::cancelEdit,
                    onConfirmEdit = historyViewModel::confirmEdit,
                    onToggleRunMap = historyViewModel::toggleRunMap,
                    onRequestRunTagEdit = historyViewModel::requestRunTagEdit,
                    onRunTagInput = historyViewModel::onRunTagInput,
                    onSaveRunTagEdit = historyViewModel::saveRunTagEdit,
                    onCancelRunTagEdit = historyViewModel::cancelRunTagEdit,
                    modifier = Modifier.fillMaxSize()
                )
            }

            composable(Route.STATS) {
                LaunchedEffect(Unit) {
                    statsViewModel.refreshStats()
                }
                StatsScreen(
                    uiState = statsViewModel.uiState,
                    onRefresh = statsViewModel::refreshStats,
                    onDateRangeChanged = statsViewModel::onDateRangeChanged,
                    onTabSelected = statsViewModel::onTabSelected,
                    onMoveSelected = statsViewModel::onMoveSelected,
                    onHiitMoveSelected = statsViewModel::onHiitMoveSelected,
                    onRouteTagSelected = statsViewModel::onRouteTagSelected,
                    onToggleRouteHeatmap = statsViewModel::toggleRouteHeatmap,
                    modifier = Modifier.fillMaxSize()
                )
            }

            composable(Route.BODY) {
                LaunchedEffect(Unit) {
                    bodyViewModel.refresh()
                    photosViewModel.refresh()
                }
                fi.okko.training_calculator.body.BodyScreen(
                    uiState = bodyViewModel.uiState,
                    onWeightInputChanged = bodyViewModel::onWeightInputChanged,
                    onWeightDateSelected = bodyViewModel::onWeightDateSelected,
                    onSaveWeight = bodyViewModel::saveBodyWeight,
                    onDeleteWeight = bodyViewModel::deleteBodyWeight,
                    onHeightCmChanged = bodyViewModel::onHeightCmChanged,
                    onHeightFeetChanged = bodyViewModel::onHeightFeetChanged,
                    onHeightInchesChanged = bodyViewModel::onHeightInchesChanged,
                    onSaveHeight = bodyViewModel::saveHeight,
                    onBpDateSelected = bodyViewModel::onBpDateSelected,
                    onBpSlotChanged = bodyViewModel::onBpSlotChanged,
                    onBpSystolicChanged = bodyViewModel::onBpSystolicChanged,
                    onBpDiastolicChanged = bodyViewModel::onBpDiastolicChanged,
                    onBpPulseChanged = bodyViewModel::onBpPulseChanged,
                    onSaveBloodPressure = bodyViewModel::saveBloodPressure,
                    onDeleteBloodPressure = bodyViewModel::deleteBloodPressure,
                    onGirthDateSelected = bodyViewModel::onGirthDateSelected,
                    onGirthWaistChanged = bodyViewModel::onGirthWaistChanged,
                    onGirthChestChanged = bodyViewModel::onGirthChestChanged,
                    onSaveGirths = bodyViewModel::saveGirths,
                    onDeleteGirth = bodyViewModel::deleteGirth,
                    photosContent = {
                        PhotosContent(
                            uiState = photosViewModel.uiState,
                            photoStorage = app.photoStorage,
                            onPhotoCaptured = photosViewModel::onPhotoCaptured,
                            onPhotoPicked = photosViewModel::onPhotoImported,
                            onOpenFullscreen = photosViewModel::openFullscreen,
                            onCloseFullscreen = photosViewModel::closeFullscreen,
                            onRequestDelete = photosViewModel::requestDelete,
                            onCancelDelete = photosViewModel::cancelDelete,
                            onConfirmDelete = photosViewModel::confirmDelete,
                            modifier = Modifier.fillMaxSize()
                        )
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            composable(Route.SETTINGS) {
                SettingsScreen(
                    uiState = settingsViewModel.uiState,
                    heartRateState = workoutViewModel.uiState.heartRateState,
                    onExportBackup = settingsViewModel::exportBackup,
                    onImportBackup = settingsViewModel::importBackup,
                    onSmbUsernameChanged = settingsViewModel::onSmbUsernameChanged,
                    onSmbHostChanged = settingsViewModel::onSmbHostChanged,
                    onSmbFolderNameChanged = settingsViewModel::onSmbFolderNameChanged,
                    onSmbPasswordChanged = settingsViewModel::onSmbPasswordChanged,
                    onSyncToNetwork = settingsViewModel::syncToNetwork,
                    onImportDataFromSmbSync = settingsViewModel::importDataFromSmbSync,
                    onSelectSmbImportOption = settingsViewModel::selectSmbImportOption,
                    onDismissSmbImportPicker = settingsViewModel::dismissSmbImportPicker,
                    onConfirmSmbImport = settingsViewModel::confirmSmbImport,
                    onDismissSmbImportConfirmation = settingsViewModel::dismissSmbImportConfirmation,
                    onResetSyncCredentials = settingsViewModel::resetSyncCredentials,
                    onDeleteLocalData = settingsViewModel::deleteLocalData,
                    onRetrySync = settingsViewModel::retrySync,
                    onInsertDefaultMoves = settingsViewModel::insertDefaultMoves,
                    // REST API
                    onRestApiUrlChanged = settingsViewModel::onRestApiUrlChanged,
                    onUsernameInput = settingsViewModel::onUsernameInput,
                    onPasswordInput = settingsViewModel::onPasswordInput,
                    onLogin = settingsViewModel::login,
                    onReloginVisibleChanged = settingsViewModel::setReloginVisible,
                    onRequestLogout = settingsViewModel::requestLogout,
                    onConfirmLogout = settingsViewModel::confirmLogout,
                    onDismissLogout = settingsViewModel::dismissLogout,
                    onSyncNow = settingsViewModel::syncNow,
                    onWeightUnitChanged = settingsViewModel::onWeightUnitChanged,
                    onHeightUnitChanged = settingsViewModel::onHeightUnitChanged,
                    // Heart-rate monitor
                    onScanHeartRateDevices = workoutViewModel::scanHeartRateDevices,
                    onConnectHeartRateDevice = workoutViewModel::connectHeartRateDevice,
                    onPairHeartRateDevice = workoutViewModel::pairHeartRateDevice,
                    onConnectHeartRate = workoutViewModel::connectHeartRateMonitor,
                    onDisconnectHeartRate = workoutViewModel::disconnectHeartRateMonitor,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

private data class TopLevelDestination(
    val route: String,
    val label: String,
    val icon: ImageVector
)

private val bottomBarDestinations = listOf(
    TopLevelDestination(Route.REGIME, "Regime", Icons.Filled.CalendarMonth),
    TopLevelDestination(Route.WORKOUT, "Workout", Icons.Filled.FitnessCenter),
    TopLevelDestination(Route.HISTORY, "History", Icons.Filled.History),
    TopLevelDestination(Route.STATS, "Stats", Icons.Filled.BarChart)
)

private val moreDestinations = listOf(
    TopLevelDestination(Route.TEMPLATES, "Templates", Icons.AutoMirrored.Filled.ListAlt),
    TopLevelDestination(Route.MOVES, "Moves", Icons.AutoMirrored.Filled.DirectionsRun),
    TopLevelDestination(Route.BODY, "Body", Icons.Filled.MonitorHeart)
)

private val routeTitles = (bottomBarDestinations + moreDestinations)
    .associate { it.route to it.label } + (Route.SETTINGS to "Settings")

internal fun NavHostController.navigateTopLevel(route: String) {
    val startDestination = graph.findStartDestination()
    val targetIsStart = route == startDestination.route
    if (targetIsStart) {
        // Tapping the tab that IS the start destination needs special handling, or the tab
        // appears dead (see BottomNavStartDestinationTest): the start entry must be popped
        // inclusively and recreated to reliably come to the foreground.
        //
        // First save the current tab's stack with a plain non-inclusive pop — the same pop a
        // normal tab switch performs — so the saved state is keyed by the popped tab and a
        // later restoreState = true switch back to it can find it. Folding this into the
        // inclusive popUpTo below (saveState = true) would key the chunk by the start
        // destination instead, leaving the tab's state unreachable, so e.g. History scroll
        // position would be lost whenever the user passes through Regime.
        popBackStack(startDestination.id, inclusive = false, saveState = true)
        navigate(route) {
            // saveState/restoreState deliberately stay false here: NavController maps the
            // popUpTo anchor (the start destination) to the last popped tab's saved chunk,
            // or to a null placeholder, so restoreState = true would either re-show the tab
            // the user just left (the dead tab again) or restore nothing and leave the
            // NavHost without a current entry. That also means the fresh start entry cannot
            // restore Regime's own prior state — an accepted trade-off of the dead-tab fix.
            popUpTo(startDestination.id) { inclusive = true }
            launchSingleTop = true
        }
    } else {
        // Standard multi-back-stack tab switch: save the outgoing tab, restore the target.
        navigate(route) {
            popUpTo(startDestination.id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppTopBar(
    currentRoute: String?,
    onSettingsClick: () -> Unit
) {
    TopAppBar(
        title = {
            Text(
                text = routeTitles[currentRoute] ?: "Training Tracker",
                style = MaterialTheme.typography.headlineMedium
            )
        },
        actions = {
            IconButton(onClick = onSettingsClick) {
                Icon(
                    imageVector = Icons.Filled.Settings,
                    contentDescription = "Settings",
                    tint = if (currentRoute == Route.SETTINGS) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background
        )
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppBottomBar(
    navController: NavHostController,
    currentRoute: String?
) {
    val showMore = rememberSaveable { mutableStateOf(false) }
    val colors = NavigationBarItemDefaults.colors(
        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
        selectedTextColor = MaterialTheme.colorScheme.primary
    )
    NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
        bottomBarDestinations.forEach { destination ->
            NavigationBarItem(
                selected = currentRoute == destination.route,
                onClick = {
                    if (currentRoute != destination.route) navController.navigateTopLevel(destination.route)
                },
                colors = colors,
                icon = { Icon(destination.icon, contentDescription = null) },
                label = { Text(destination.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            )
        }
        NavigationBarItem(
            selected = moreDestinations.any { it.route == currentRoute },
            onClick = { showMore.value = true },
            colors = colors,
            icon = { Icon(Icons.Filled.MoreHoriz, contentDescription = null) },
            label = { Text("More") }
        )
    }
    if (showMore.value) {
        ModalBottomSheet(onDismissRequest = { showMore.value = false }) {
            Text("More", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.titleLarge)
            moreDestinations.forEach { destination ->
                ListItem(
                    modifier = Modifier.clickable {
                        showMore.value = false
                        if (currentRoute != destination.route) navController.navigateTopLevel(destination.route)
                    },
                    leadingContent = { Icon(destination.icon, null, tint = MaterialTheme.colorScheme.primary) },
                    headlineContent = { Text(destination.label) },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) }
                )
            }
        }
    }
}
