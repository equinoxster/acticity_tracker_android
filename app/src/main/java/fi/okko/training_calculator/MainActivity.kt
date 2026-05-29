package fi.okko.training_calculator

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.Image
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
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
import fi.okko.training_calculator.sync.SmbSyncService
import fi.okko.training_calculator.sync.XmlBackupService
import fi.okko.training_calculator.ui.theme.Training_calculatorTheme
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
        AppViewModelFactory(
            moveRepository = moveRepository,
            workoutRepository = workoutRepository,
            backupService = backupService,
            smbSyncService = smbSyncService,
            syncSettingsStore = syncSettingsStore,
            settingsDataService = settingsDataService
        )
    }

    val navController = rememberNavController()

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

    LaunchedEffect(settingsViewModel.uiState.dataReloadVersion) {
        if (settingsViewModel.uiState.dataReloadVersion > 0) {
            movesViewModel.refreshMoves()
            workoutViewModel.refreshMoves()
            workoutViewModel.refreshEntries()
            historyViewModel.refreshHistory()
            statsViewModel.refreshStats()
            workoutViewModel.refreshTemplates()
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
                        onSelectMove = workoutViewModel::onSelectMove,
                        onRepsChanged = workoutViewModel::onRepsChanged,
                        onWeightChanged = workoutViewModel::onWeightChanged,
                        onTemplateNameChanged = workoutViewModel::onTemplateNameChanged,
                        onSelectTemplate = workoutViewModel::onSelectTemplate,
                        onStartWorkout = workoutViewModel::startWorkout,
                        onStartWorkoutFromTemplate = {
                            workoutViewModel.uiState.selectedTemplateId?.let(workoutViewModel::startWorkoutFromTemplate)
                        },
                        onDeleteSelectedTemplate = workoutViewModel::deleteSelectedTemplate,
                        onSaveAsTemplate = workoutViewModel::saveCurrentWorkoutAsTemplate,
                        onAddSet = workoutViewModel::addSetEntry,
                        onEndWorkout = workoutViewModel::endWorkout,
                        onAddExtraSet = workoutViewModel::addExtraSetInCopyMode,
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
                        onHeightChange = movesViewModel::onHeightChange,
                        onGroupChange = movesViewModel::onGroupChange,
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
                        onToggleExpand = historyViewModel::toggleExpand,
                        onRefresh = historyViewModel::refreshHistory,
                        onRequestDelete = { workoutId ->
                            val workout = historyViewModel.uiState.workouts.firstOrNull { it.id == workoutId }
                            if (workout != null) {
                                historyViewModel.requestDelete(workout)
                            }
                        },
                        onCopyWorkout = { workoutId ->
                            workoutViewModel.startWorkoutFromHistory(workoutId)
                            navController.navigate(Route.WORKOUT)
                        },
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
                        modifier = Modifier.fillMaxSize()
                    )
                }

                composable(Route.SETTINGS) {
                    SettingsScreen(
                        uiState = settingsViewModel.uiState,
                        onExportBackup = settingsViewModel::exportBackup,
                        onImportBackup = settingsViewModel::importBackup,
                        onSmbUsernameChanged = settingsViewModel::onSmbUsernameChanged,
                        onSmbFolderNameChanged = settingsViewModel::onSmbFolderNameChanged,
                        onSmbPasswordChanged = settingsViewModel::onSmbPasswordChanged,
                        onSyncToNetwork = settingsViewModel::syncToNetwork,
                        onResetSyncCredentials = settingsViewModel::resetSyncCredentials,
                        onDeleteLocalData = settingsViewModel::deleteLocalData,
                        onRetrySync = settingsViewModel::retrySync,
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
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        NavigationButton(
            label = "Workout",
            onClick = { navController.navigate(Route.WORKOUT) }
        )
        NavigationButton(
            label = "Moves",
            onClick = { navController.navigate(Route.MOVES) }
        )
        NavigationButton(
            label = "History",
            onClick = { navController.navigate(Route.HISTORY) }
        )
        NavigationButton(
            label = "Stats",
            onClick = { navController.navigate(Route.STATS) }
        )
        NavigationButton(
            label = "Settings",
            imageResId = R.drawable.settings,
            onClick = { navController.navigate(Route.SETTINGS) }
        )
    }
}

@Composable
private fun NavigationButton(
    label: String,
    imageResId: Int? = null,
    onClick: () -> Unit
) {
    TextButton(onClick = onClick) {
        if (imageResId == null) {
            Text(label)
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
