package fi.okko.training_calculator

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.Image
import androidx.compose.material3.Scaffold
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import fi.okko.training_calculator.data.MoveRepository
import fi.okko.training_calculator.data.TrainingDbHelper
import fi.okko.training_calculator.data.WorkoutRepository
import fi.okko.training_calculator.history.HistoryScreen
import fi.okko.training_calculator.history.HistoryViewModel
import fi.okko.training_calculator.moves.MoveManagementScreen
import fi.okko.training_calculator.moves.MovesViewModel
import fi.okko.training_calculator.navigation.Route
import fi.okko.training_calculator.settings.SettingsDataService
import fi.okko.training_calculator.settings.SettingsScreen
import fi.okko.training_calculator.settings.SyncSettingsStore
import fi.okko.training_calculator.settings.SettingsViewModel
import fi.okko.training_calculator.stats.StatsScreen
import fi.okko.training_calculator.stats.StatsViewModel
import fi.okko.training_calculator.sync.RestApiSyncService
import fi.okko.training_calculator.sync.SmbSyncService
import fi.okko.training_calculator.sync.XmlBackupService
import fi.okko.training_calculator.ui.theme.Training_calculatorTheme
import fi.okko.training_calculator.workout.TemplateManagementScreen
import fi.okko.training_calculator.workout.WorkoutScreen
import fi.okko.training_calculator.workout.WorkoutViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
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
    val moveRepository = remember {
        MoveRepository(TrainingDbHelper(context.applicationContext))
    }
    val workoutRepository = remember {
        WorkoutRepository(TrainingDbHelper(context.applicationContext))
    }
    val factory = remember(moveRepository, workoutRepository) {
        val appContext = context.applicationContext
        val backupService = XmlBackupService(appContext)
        val smbSyncService = SmbSyncService(backupService)
        val syncSettingsStore = SyncSettingsStore(appContext)
        val settingsDataService = SettingsDataService(appContext)
        val restApiSyncService = RestApiSyncService(syncSettingsStore, moveRepository, workoutRepository)
        AppViewModelFactory(
            moveRepository = moveRepository,
            workoutRepository = workoutRepository,
            backupService = backupService,
            smbSyncService = smbSyncService,
            syncSettingsStore = syncSettingsStore,
            settingsDataService = settingsDataService,
            restApiSyncService = restApiSyncService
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

    LaunchedEffect(workoutViewModel.uiState.completedWorkoutVersion) {
        if (workoutViewModel.uiState.completedWorkoutVersion > 0) {
            historyViewModel.refreshHistory()
            movesViewModel.refreshMoves()
        }
    }

    LaunchedEffect(workoutViewModel.uiState.completedHiitWorkoutVersion) {
        if (workoutViewModel.uiState.completedHiitWorkoutVersion > 0) {
            statsViewModel.refreshStats()
            historyViewModel.refreshHistory()
        }
    }

    LaunchedEffect(historyViewModel.uiState.templateSavedVersion) {
        if (historyViewModel.uiState.templateSavedVersion > 0) {
            workoutViewModel.refreshTemplates()
        }
    }

    LaunchedEffect(settingsViewModel.uiState.dataReloadVersion) {
        if (settingsViewModel.uiState.dataReloadVersion > 0) {
            movesViewModel.refreshMoves()
            workoutViewModel.refreshMoves()
            workoutViewModel.refreshEntries()
            historyViewModel.refreshHistory()
            statsViewModel.refreshStats()
            workoutViewModel.refreshTemplates()
            workoutViewModel.refreshHiitTemplates()
        }
    }

    Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
        ) {
            NavigationBar(
                navController = navController,
                currentRoute = currentRoute,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(16.dp))

            NavHost(
                navController = navController,
                startDestination = Route.WORKOUT,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 16.dp)
            ) {
                composable(Route.WORKOUT) {
                    LaunchedEffect(Unit) {
                        workoutViewModel.refreshMoves()
                        workoutViewModel.refreshTemplates()
                        workoutViewModel.refreshEntries()
                    }
                    WorkoutScreen(
                        uiState = workoutViewModel.uiState,
                        onWorkoutModeChanged = workoutViewModel::onWorkoutModeChanged,
                        onSelectMove = workoutViewModel::onSelectMove,
                        onRepsChanged = workoutViewModel::onRepsChanged,
                        onWeightChanged = workoutViewModel::onWeightChanged,
                        onStartWorkout = workoutViewModel::startWorkout,
                        onStartWorkoutFromTemplate = workoutViewModel::startWorkoutFromTemplate,
                        onSelectHiitTemplate = workoutViewModel::onSelectHiitTemplate,
                        onStartHiitWorkoutFromTemplate = workoutViewModel::startHiitWorkoutFromTemplate,
                        onAddSet = workoutViewModel::addSetEntry,
                        onEndWorkout = workoutViewModel::endWorkout,
                        onDiscardWorkout = workoutViewModel::discardWorkout,
                        onAddExtraSet = workoutViewModel::addExtraSetInCopyMode,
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
                        onDeleteSelectedTemplate = workoutViewModel::deleteSelectedTemplate,
                        onOpenTemplateEditorCreate = workoutViewModel::openTemplateEditorForCreate,
                        onOpenTemplateEditorEdit = {
                            workoutViewModel.uiState.selectedTemplateId?.let(workoutViewModel::openTemplateEditorForEdit)
                        },
                        onCloseTemplateEditor = workoutViewModel::closeTemplateEditor,
                        onAddTemplateDraftEntry = workoutViewModel::addTemplateDraftEntry,
                        onRemoveTemplateDraftEntry = workoutViewModel::removeTemplateDraftEntry,
                        onMoveTemplateDraftEntryUp = workoutViewModel::moveTemplateDraftEntryUp,
                        onMoveTemplateDraftEntryDown = workoutViewModel::moveTemplateDraftEntryDown,
                        onTemplateDraftMoveChanged = workoutViewModel::onTemplateDraftMoveChanged,
                        onTemplateDraftRepsChanged = workoutViewModel::onTemplateDraftRepsChanged,
                        onTemplateDraftWeightChanged = workoutViewModel::onTemplateDraftWeightChanged,
                        onSaveTemplateFromEditor = workoutViewModel::saveTemplateFromEditor,
                        onConfirmTemplateOverwrite = { workoutViewModel.saveTemplateFromEditor(overwriteOnConflict = true) },
                        onDismissTemplateOverwrite = workoutViewModel::dismissTemplateOverwritePrompt,
                        onHiitTemplateNameChanged = workoutViewModel::onHiitTemplateNameChanged,
                        onSelectHiitTemplate = workoutViewModel::onSelectHiitTemplate,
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
                        onInputWeightNoteChange = movesViewModel::onInputWeightNoteChange,
                        onHeightChange = movesViewModel::onHeightChange,
                        onGroupChange = movesViewModel::onGroupChange,
                        onShowCreateEditor = movesViewModel::showCreateEditor,
                        onToggleShowDisabled = movesViewModel::toggleShowDisabled,
                        onEdit = movesViewModel::startEditing,
                        onSave = movesViewModel::saveMove,
                        onCancelEdit = movesViewModel::cancelEditing,
                        onDelete = movesViewModel::requestDelete,
                        onDisableEnable = movesViewModel::toggleMoveEnabled,
                        onDismissUsedMoveDialog = movesViewModel::dismissUsedMoveDialog,
                        onConfirmDisableUsedMove = movesViewModel::confirmDisableUsedMove,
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
                        onTemplateNameChanged = historyViewModel::onSaveTemplateNameChanged,
                        onCancelSaveTemplate = historyViewModel::cancelSaveWorkoutAsTemplate,
                        onConfirmSaveTemplate = historyViewModel::confirmSaveWorkoutAsTemplate,
                        onCancelDelete = historyViewModel::cancelDelete,
                        onConfirmDelete = historyViewModel::confirmDelete,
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
                        modifier = Modifier.fillMaxSize()
                    )
                }

                composable(Route.SETTINGS) {
                    SettingsScreen(
                        uiState = settingsViewModel.uiState,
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
                        onRestApiKeyChanged = settingsViewModel::onRestApiKeyChanged,
                        onRestWorkoutPostPathChanged = settingsViewModel::onRestWorkoutPostPathChanged,
                        onSyncDataFromRestApi = settingsViewModel::syncDataFromRestApi,
                        onSyncAllDataToRestApi = settingsViewModel::syncAllDataToRestApi,
                        onPushAllMovesToRestApi = settingsViewModel::pushAllMovesToRestApi,
                        onResetRestApiCredentials = settingsViewModel::resetRestApiCredentials,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}

@Composable
private fun NavigationBar(
    navController: NavHostController,
    currentRoute: String?,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        NavigationButton(
            label = "Workout",
            selected = currentRoute == Route.WORKOUT,
            onClick = { navController.navigate(Route.WORKOUT) }
        )
        NavigationButton(
            label = "Templates",
            selected = currentRoute == Route.TEMPLATES,
            onClick = { navController.navigate(Route.TEMPLATES) }
        )
        NavigationButton(
            label = "Moves",
            selected = currentRoute == Route.MOVES,
            onClick = { navController.navigate(Route.MOVES) }
        )
        NavigationButton(
            label = "History",
            selected = currentRoute == Route.HISTORY,
            onClick = { navController.navigate(Route.HISTORY) }
        )
        NavigationButton(
            label = "Stats",
            selected = currentRoute == Route.STATS,
            onClick = { navController.navigate(Route.STATS) }
        )
        NavigationButton(
            label = "Settings",
            imageResId = R.drawable.settings,
            selected = currentRoute == Route.SETTINGS,
            onClick = { navController.navigate(Route.SETTINGS) }
        )
    }
}

@Composable
private fun NavigationButton(
    label: String,
    imageResId: Int? = null,
    selected: Boolean = false,
    onClick: () -> Unit
) {
    TextButton(onClick = onClick) {
        if (imageResId == null) {
            Text(
                text = label,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
            )
        } else {
            Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                Image(
                    painter = painterResource(id = imageResId),
                    contentDescription = label,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
