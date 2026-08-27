package fi.okko.training_calculator

import android.app.Application
import fi.okko.training_calculator.data.BloodPressureRepository
import fi.okko.training_calculator.data.BodyGirthRepository
import fi.okko.training_calculator.data.BodyWeightRepository
import fi.okko.training_calculator.data.MoveRepository
import fi.okko.training_calculator.data.PhotoRepository
import fi.okko.training_calculator.data.ProfileRepository
import fi.okko.training_calculator.data.RegimeRepository
import fi.okko.training_calculator.data.RunRepository
import fi.okko.training_calculator.data.TrainingDbHelper
import fi.okko.training_calculator.data.WorkoutRepository
import fi.okko.training_calculator.heartrate.HeartRateMonitor
import fi.okko.training_calculator.photos.PhotoStorage
import fi.okko.training_calculator.settings.DisplayPrefs
import fi.okko.training_calculator.settings.SettingsDataService
import fi.okko.training_calculator.settings.SyncSettingsStore
import fi.okko.training_calculator.sync.PhotosApiClient
import fi.okko.training_calculator.sync.RestApiSyncService
import fi.okko.training_calculator.sync.SmbSyncService
import fi.okko.training_calculator.sync.XmlBackupService

/**
 * Application-level composition root. The single shared TrainingDbHelper (and the
 * repositories over it) must be reachable from both MainActivity and
 * HiitSessionService, so they live here instead of inside the Activity's composition.
 */
class TrainingApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val db = dbHelper.writableDatabase
        check(db.version == TrainingDbHelper.SCHEMA_VERSION) {
            "Database version mismatch: expected ${TrainingDbHelper.SCHEMA_VERSION}, got ${db.version}"
        }
    }

    val dbHelper: TrainingDbHelper by lazy { TrainingDbHelper(this) }
    val moveRepository: MoveRepository by lazy { MoveRepository(dbHelper) }
    val workoutRepository: WorkoutRepository by lazy { WorkoutRepository(dbHelper) }
    val regimeRepository: RegimeRepository by lazy { RegimeRepository(dbHelper, workoutRepository) }
    val bodyWeightRepository: BodyWeightRepository by lazy { BodyWeightRepository(dbHelper) }
    val profileRepository: ProfileRepository by lazy { ProfileRepository(dbHelper) }
    val bloodPressureRepository: BloodPressureRepository by lazy { BloodPressureRepository(dbHelper) }
    val bodyGirthRepository: BodyGirthRepository by lazy { BodyGirthRepository(dbHelper) }
    val runRepository: RunRepository by lazy { RunRepository(dbHelper) }
    val photoRepository: PhotoRepository by lazy { PhotoRepository(dbHelper) }
    val heartRateMonitor: HeartRateMonitor by lazy { HeartRateMonitor(this) }
    val photoStorage: PhotoStorage by lazy { PhotoStorage(this) }
    val photosApiClient: PhotosApiClient by lazy { PhotosApiClient(syncSettingsStore) }
    val backupService: XmlBackupService by lazy { XmlBackupService(this, dbHelper) }
    val smbSyncService: SmbSyncService by lazy { SmbSyncService(backupService) }
    val syncSettingsStore: SyncSettingsStore by lazy { SyncSettingsStore(this) }
    val displayPrefs: DisplayPrefs by lazy { DisplayPrefs(this) }
    val settingsDataService: SettingsDataService by lazy { SettingsDataService(dbHelper) }
    val restApiSyncService: RestApiSyncService by lazy {
        RestApiSyncService(
            syncSettingsStore, moveRepository, workoutRepository, regimeRepository, dbHelper,
            bodyWeightRepository, profileRepository, bloodPressureRepository, bodyGirthRepository, runRepository
        )
    }
}
