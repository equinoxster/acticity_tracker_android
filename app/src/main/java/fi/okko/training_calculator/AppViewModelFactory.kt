package fi.okko.training_calculator

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import fi.okko.training_calculator.body.BodyViewModel
import fi.okko.training_calculator.data.BloodPressureRepository
import fi.okko.training_calculator.data.BodyGirthRepository
import fi.okko.training_calculator.data.BodyWeightRepository
import fi.okko.training_calculator.data.MoveRepository
import fi.okko.training_calculator.data.PhotoRepository
import fi.okko.training_calculator.data.ProfileRepository
import fi.okko.training_calculator.data.RegimeRepository
import fi.okko.training_calculator.data.RunRepository
import fi.okko.training_calculator.data.WorkoutRepository
import fi.okko.training_calculator.history.HistoryViewModel
import fi.okko.training_calculator.moves.MovesViewModel
import fi.okko.training_calculator.photos.PhotoStorage
import fi.okko.training_calculator.photos.PhotosViewModel
import fi.okko.training_calculator.regime.RegimeViewModel
import fi.okko.training_calculator.settings.DisplayPrefs
import fi.okko.training_calculator.settings.SettingsDataService
import fi.okko.training_calculator.settings.SyncSettingsStore
import fi.okko.training_calculator.settings.SettingsViewModel
import fi.okko.training_calculator.stats.StatsViewModel
import fi.okko.training_calculator.sync.PhotosApiClient
import fi.okko.training_calculator.sync.RestApiSyncService
import fi.okko.training_calculator.sync.SmbSyncService
import fi.okko.training_calculator.sync.XmlBackupService
import fi.okko.training_calculator.workout.WorkoutViewModel
import fi.okko.training_calculator.heartrate.HeartRateMonitor

class AppViewModelFactory(
    private val appContext: Context,
    private val moveRepository: MoveRepository,
    private val workoutRepository: WorkoutRepository,
    private val regimeRepository: RegimeRepository,
    private val backupService: XmlBackupService,
    private val smbSyncService: SmbSyncService,
    private val syncSettingsStore: SyncSettingsStore,
    private val settingsDataService: SettingsDataService,
    private val restApiSyncService: RestApiSyncService,
    private val bodyWeightRepository: BodyWeightRepository,
    private val profileRepository: ProfileRepository,
    private val bloodPressureRepository: BloodPressureRepository,
    private val bodyGirthRepository: BodyGirthRepository,
    private val displayPrefs: DisplayPrefs,
    private val runRepository: RunRepository,
    private val photoRepository: PhotoRepository,
    private val photosApiClient: PhotosApiClient,
    private val photoStorage: PhotoStorage,
    private val heartRateMonitor: HeartRateMonitor
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return when {
            modelClass.isAssignableFrom(MovesViewModel::class.java) -> MovesViewModel(moveRepository) as T
            modelClass.isAssignableFrom(WorkoutViewModel::class.java) ->
                WorkoutViewModel(
                    moveRepository = moveRepository,
                    workoutRepository = workoutRepository,
                    restApiSyncService = restApiSyncService,
                    appContext = appContext,
                    runRepository = runRepository,
                    heartRateMonitor = heartRateMonitor
                ) as T
            modelClass.isAssignableFrom(HistoryViewModel::class.java) ->
                HistoryViewModel(workoutRepository, runRepository) as T
            modelClass.isAssignableFrom(StatsViewModel::class.java) ->
                StatsViewModel(workoutRepository, runRepository, regimeRepository) as T
            modelClass.isAssignableFrom(BodyViewModel::class.java) ->
                BodyViewModel(bodyWeightRepository, profileRepository, bloodPressureRepository, bodyGirthRepository, displayPrefs) as T
            modelClass.isAssignableFrom(RegimeViewModel::class.java) ->
                RegimeViewModel(regimeRepository, workoutRepository) as T
            modelClass.isAssignableFrom(PhotosViewModel::class.java) ->
                PhotosViewModel(photoRepository, photosApiClient, photoStorage) as T
            modelClass.isAssignableFrom(SettingsViewModel::class.java) ->
                SettingsViewModel(
                    moveRepository = moveRepository,
                    workoutRepository = workoutRepository,
                    backupService = backupService,
                    smbSyncService = smbSyncService,
                    syncSettingsStore = syncSettingsStore,
                    settingsDataService = settingsDataService,
                    restApiSyncService = restApiSyncService,
                    displayPrefs = displayPrefs,
                    photoStorage = photoStorage
                ) as T
            else -> throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }
}
