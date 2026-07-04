package fi.okko.training_calculator.settings

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.okko.training_calculator.data.MoveRepository
import fi.okko.training_calculator.sync.NetworkSyncResult
import fi.okko.training_calculator.sync.RestApiResult
import fi.okko.training_calculator.sync.RestApiSyncService
import fi.okko.training_calculator.sync.RestUploadResult
import fi.okko.training_calculator.sync.RestSyncResult
import fi.okko.training_calculator.sync.SmbBackupImportItem
import fi.okko.training_calculator.sync.SmbSyncService
import fi.okko.training_calculator.sync.SyncFailureReason
import fi.okko.training_calculator.sync.XmlBackupService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SettingsUiState(
    val dataReloadVersion: Int = 0,
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val syncWarningMessage: String? = null,
    val showSyncRetry: Boolean = false,
    val smbUsername: String = "",
    val smbUsernameError: String? = null,
    val smbHost: String = "",
    val smbHostError: String? = null,
    val smbFolderName: String = "",
    val smbFolderNameError: String? = null,
    val smbPassword: String = "",
    val smbPasswordError: String? = null,
    val smbImportOptions: List<SmbImportOption> = emptyList(),
    val showSmbImportPicker: Boolean = false,
    val showSmbImportConfirmation: Boolean = false,
    val selectedSmbImportOption: SmbImportOption? = null,
    val lastSuccessfulSyncAt: Long? = null,
    val syncTargetUrl: String = "",
    val hasMoves: Boolean = false,
    // REST API
    val restApiUrl: String = "",
    val restApiKey: String = "",
    val restWorkoutPostPath: String = "",
    val lastSuccessfulRestSyncAt: Long? = null,
)

data class SmbImportOption(
    val fileName: String,
    val displayLabel: String
)

class SettingsViewModel(
    private val moveRepository: MoveRepository,
    private val backupService: XmlBackupService,
    private val smbSyncService: SmbSyncService,
    private val syncSettingsStore: SyncSettingsStore,
    private val settingsDataService: SettingsDataService,
    private val restApiSyncService: RestApiSyncService
) : ViewModel() {

    var uiState by mutableStateOf(
        // Placeholder until init loads persisted settings off the main thread.
        // hasMoves = true keeps "Insert default moves" disabled rather than
        // flashing enabled before the real count arrives.
        SettingsUiState(
            smbHost = SmbSyncService.DEFAULT_SMB_HOST,
            syncTargetUrl = SmbSyncService.buildSmbUrl(
                username = "",
                host = SmbSyncService.DEFAULT_SMB_HOST,
                folderName = ""
            ),
            hasMoves = true,
            restWorkoutPostPath = SyncSettingsStore.DEFAULT_REST_WORKOUT_POST_PATH
        )
    )
        private set

    // Prefs writes are disk + crypto work, so they run off the main thread; the
    // single lane keeps rapid keystroke writes landing in submission order instead
    // of racing last-writer-wins across parallel IO workers.
    @OptIn(ExperimentalCoroutinesApi::class)
    private val persistDispatcher = Dispatchers.IO.limitedParallelism(1)

    // Deliberately NOT viewModelScope: a write queued right before the user backs
    // out of the activity must still land, like the synchronous writes it replaced
    // (and like apply()) did. Writes are short; the scope is never cancelled.
    private val persistScope = CoroutineScope(SupervisorJob() + persistDispatcher)

    // Set by any user-initiated credential change so a slow first load cannot
    // clobber values typed (or reset) while the store was still being read.
    private var credentialsEdited = false

    private fun persistAsync(write: () -> Unit) {
        persistScope.launch { write() }
    }

    private fun persistUserEdit(write: () -> Unit) {
        credentialsEdited = true
        persistAsync(write)
    }

    init {
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val username = syncSettingsStore.getSmbUsername()
                val host = syncSettingsStore.getSmbHost()
                val folderName = syncSettingsStore.getSmbFolderName()
                SettingsUiState(
                    smbUsername = username,
                    smbHost = host,
                    smbFolderName = folderName,
                    smbPassword = syncSettingsStore.getSmbPassword(),
                    lastSuccessfulSyncAt = syncSettingsStore.getLastSuccessfulSyncAt(),
                    syncTargetUrl = SmbSyncService.buildSmbUrl(
                        username = username,
                        host = host,
                        folderName = folderName
                    ),
                    hasMoves = moveRepository.getMoveCount() > 0,
                    restApiUrl = syncSettingsStore.getRestApiUrl(),
                    restApiKey = syncSettingsStore.getRestApiKey(),
                    restWorkoutPostPath = syncSettingsStore.getRestWorkoutPostPath(),
                    lastSuccessfulRestSyncAt = syncSettingsStore.getLastSuccessfulRestSyncAt()
                )
            }
            // copy() so any state produced meanwhile (isBusy, statusMessage, …)
            // is preserved instead of clobbered by a whole-state replacement.
            uiState = if (credentialsEdited) {
                // The user already edited credential fields during the load; keep
                // everything typed and merge only the non-credential facts.
                uiState.copy(
                    lastSuccessfulSyncAt = loaded.lastSuccessfulSyncAt,
                    hasMoves = loaded.hasMoves,
                    lastSuccessfulRestSyncAt = loaded.lastSuccessfulRestSyncAt
                )
            } else {
                uiState.copy(
                    smbUsername = loaded.smbUsername,
                    smbHost = loaded.smbHost,
                    smbFolderName = loaded.smbFolderName,
                    smbPassword = loaded.smbPassword,
                    lastSuccessfulSyncAt = loaded.lastSuccessfulSyncAt,
                    syncTargetUrl = loaded.syncTargetUrl,
                    hasMoves = loaded.hasMoves,
                    restApiUrl = loaded.restApiUrl,
                    restApiKey = loaded.restApiKey,
                    restWorkoutPostPath = loaded.restWorkoutPostPath,
                    lastSuccessfulRestSyncAt = loaded.lastSuccessfulRestSyncAt
                )
            }
        }
    }

    fun onSmbUsernameChanged(username: String) {
        persistUserEdit { syncSettingsStore.setSmbUsername(username) }
        uiState = uiState.copy(
            smbUsername = username,
            smbUsernameError = null,
            syncTargetUrl = SmbSyncService.buildSmbUrl(
                username = username,
                host = uiState.smbHost,
                folderName = uiState.smbFolderName
            )
        )
    }

    fun onSmbHostChanged(host: String) {
        persistUserEdit { syncSettingsStore.setSmbHost(host) }
        uiState = uiState.copy(
            smbHost = host,
            smbHostError = null,
            syncTargetUrl = SmbSyncService.buildSmbUrl(
                username = uiState.smbUsername,
                host = host,
                folderName = uiState.smbFolderName
            )
        )
    }

    fun onSmbFolderNameChanged(folderName: String) {
        persistUserEdit { syncSettingsStore.setSmbFolderName(folderName) }
        uiState = uiState.copy(
            smbFolderName = folderName,
            smbFolderNameError = null,
            syncTargetUrl = SmbSyncService.buildSmbUrl(
                username = uiState.smbUsername,
                host = uiState.smbHost,
                folderName = folderName
            )
        )
    }

    fun onSmbPasswordChanged(password: String) {
        uiState = uiState.copy(
            smbPassword = password,
            smbPasswordError = null
        )
        persistUserEdit { syncSettingsStore.setSmbPassword(password) }
    }

    fun exportBackup(uri: Uri) {
        runBusyTask {
            val result = withContext(Dispatchers.IO) { backupService.exportToUri(uri) }
            if (result.isSuccess) {
                uiState = uiState.copy(statusMessage = "XML backup exported successfully.")
                performSync(isAutomatic = true)
            } else {
                uiState = uiState.copy(statusMessage = "Export failed: ${result.exceptionOrNull()?.message ?: "Unknown error"}")
            }
        }
    }

    fun importBackup(uri: Uri) {
        runBusyTask {
            val result = withContext(Dispatchers.IO) { backupService.importFromUri(uri) }
            if (result.isSuccess) {
                uiState = uiState.copy(
                    statusMessage = "XML backup imported. Local data was replaced.",
                    dataReloadVersion = uiState.dataReloadVersion + 1
                )
                reloadMoveCount()
                performSync(isAutomatic = true)
            } else {
                uiState = uiState.copy(statusMessage = "Import failed: ${result.exceptionOrNull()?.message ?: "Unknown error"}")
            }
        }
    }

    fun syncToNetwork() {
        runBusyTask {
            performSync(isAutomatic = false)
        }
    }

    fun deleteLocalData() {
        runBusyTask {
            val result = withContext(Dispatchers.IO) { settingsDataService.clearTrainingData() }
            if (result.isSuccess) {
                uiState = uiState.copy(
                    statusMessage = "Local data deleted.",
                    dataReloadVersion = uiState.dataReloadVersion + 1,
                    syncWarningMessage = null,
                    showSyncRetry = false
                )
                reloadMoveCount()
            } else {
                uiState = uiState.copy(
                    statusMessage = "Delete failed: ${result.exceptionOrNull()?.message ?: "Unknown error"}"
                )
            }
        }
    }

    fun resetSyncCredentials() {
        viewModelScope.launch {
            // persistDispatcher (not plain IO) so the clear lands after any
            // keystroke writes still queued in the single lane.
            credentialsEdited = true
            val host = withContext(persistDispatcher) {
                syncSettingsStore.clearSyncCredentials()
                syncSettingsStore.getSmbHost()
            }
            uiState = uiState.copy(
                smbUsername = "",
                smbHost = host,
                smbFolderName = "",
                smbPassword = "",
                smbUsernameError = null,
                smbHostError = null,
                smbFolderNameError = null,
                smbPasswordError = null,
                syncWarningMessage = null,
                showSyncRetry = false,
                syncTargetUrl = SmbSyncService.buildSmbUrl(
                    username = "",
                    host = host,
                    folderName = ""
                ),
                statusMessage = "Sync credentials cleared."
            )
        }
    }

    fun retrySync() {
        syncToNetwork()
    }

    fun importDataFromSmbSync() {
        runBusyTask {
            val creds = getValidatedSmbCredentialsForImport() ?: return@runBusyTask
            val result = withContext(Dispatchers.IO) {
                smbSyncService.listBackupFilesForImport(
                    username = creds.username,
                    host = creds.host,
                    folderName = creds.folderName,
                    password = creds.password
                )
            }

            result.fold(
                onSuccess = { items ->
                    if (items.isEmpty()) {
                        uiState = uiState.copy(
                            statusMessage = "No SMB backup files found in the sync folder.",
                            smbImportOptions = emptyList(),
                            showSmbImportPicker = false,
                            showSmbImportConfirmation = false,
                            selectedSmbImportOption = null
                        )
                    } else {
                        uiState = uiState.copy(
                            smbImportOptions = items.map { it.toOption() },
                            showSmbImportPicker = true,
                            showSmbImportConfirmation = false,
                            selectedSmbImportOption = null,
                            statusMessage = "Select a backup to import."
                        )
                    }
                },
                onFailure = { error ->
                    uiState = uiState.copy(
                        statusMessage = "SMB import list failed: ${error.message ?: "Unknown error"}",
                        smbImportOptions = emptyList(),
                        showSmbImportPicker = false,
                        showSmbImportConfirmation = false,
                        selectedSmbImportOption = null
                    )
                }
            )
        }
    }

    fun selectSmbImportOption(fileName: String) {
        val selectedOption = uiState.smbImportOptions.firstOrNull { it.fileName == fileName } ?: return
        uiState = uiState.copy(
            selectedSmbImportOption = selectedOption,
            showSmbImportPicker = false,
            showSmbImportConfirmation = true
        )
    }

    fun dismissSmbImportPicker() {
        uiState = uiState.copy(
            showSmbImportPicker = false,
            smbImportOptions = emptyList(),
            selectedSmbImportOption = null
        )
    }

    fun dismissSmbImportConfirmation() {
        uiState = uiState.copy(
            showSmbImportConfirmation = false,
            selectedSmbImportOption = null,
            smbImportOptions = emptyList()
        )
    }

    fun confirmSmbImport() {
        val selectedOption = uiState.selectedSmbImportOption ?: return
        uiState = uiState.copy(showSmbImportConfirmation = false)

        runBusyTask {
            val creds = getValidatedSmbCredentialsForImport() ?: return@runBusyTask
            val downloadResult = withContext(Dispatchers.IO) {
                smbSyncService.downloadBackupFileBytes(
                    username = creds.username,
                    host = creds.host,
                    folderName = creds.folderName,
                    password = creds.password,
                    fileName = selectedOption.fileName
                )
            }

            val importResult = downloadResult.fold(
                onSuccess = { bytes -> withContext(Dispatchers.IO) { backupService.importFromBytes(bytes) } },
                onFailure = { error -> Result.failure(error) }
            )

            if (importResult.isSuccess) {
                uiState = uiState.copy(
                    statusMessage = "SMB backup imported (${selectedOption.displayLabel}). Local data was replaced.",
                    dataReloadVersion = uiState.dataReloadVersion + 1,
                    smbImportOptions = emptyList(),
                    selectedSmbImportOption = null,
                    showSmbImportPicker = false,
                    showSmbImportConfirmation = false
                )
                reloadMoveCount()
            } else {
                uiState = uiState.copy(
                    statusMessage = "SMB import failed: ${importResult.exceptionOrNull()?.message ?: "Unknown error"}",
                    smbImportOptions = emptyList(),
                    selectedSmbImportOption = null,
                    showSmbImportPicker = false,
                    showSmbImportConfirmation = false
                )
            }
        }
    }

    // ── REST API ─────────────────────────────────────────────────────────────

    fun onRestApiUrlChanged(url: String) {
        persistUserEdit { syncSettingsStore.setRestApiUrl(url) }
        uiState = uiState.copy(restApiUrl = url)
    }

    fun onRestApiKeyChanged(key: String) {
        persistUserEdit { syncSettingsStore.setRestApiKey(key) }
        uiState = uiState.copy(restApiKey = key)
    }

    fun onRestWorkoutPostPathChanged(path: String) {
        persistUserEdit { syncSettingsStore.setRestWorkoutPostPath(path) }
        uiState = uiState.copy(restWorkoutPostPath = path)
    }

    fun syncDataFromRestApi() {
        runBusyTask {
            val result = withContext(Dispatchers.IO) { restApiSyncService.pullAndImportData() }
            when (result) {
                is RestSyncResult.Success -> {
                    val s = result.stats
                    val syncedAt = System.currentTimeMillis()
                    withContext(persistDispatcher) { syncSettingsStore.setLastSuccessfulRestSyncAt(syncedAt) }
                    reloadMoveCount()
                    uiState = uiState.copy(
                        lastSuccessfulRestSyncAt = syncedAt,
                        statusMessage = "REST sync done. " +
                            "Moves: +${s.importedMoves}, Workouts: +${s.importedWorkouts}, " +
                            "HIIT: +${s.importedHiitWorkouts}, Templates: +${s.importedTemplates}, " +
                            "HIIT Templates: +${s.importedHiitTemplates}.",
                        dataReloadVersion = uiState.dataReloadVersion + 1
                    )
                }
                RestSyncResult.NotConfigured -> uiState = uiState.copy(
                    statusMessage = "REST API URL and key must be configured before syncing."
                )
                is RestSyncResult.Failure -> uiState = uiState.copy(
                    statusMessage = "REST sync failed: ${result.message}"
                )
            }
        }
    }

    fun syncAllDataToRestApi() {
        runBusyTask {
            val result = withContext(Dispatchers.IO) { restApiSyncService.pushAllDataToServer() }
            uiState = uiState.copy(
                statusMessage = when (result) {
                    RestUploadResult.NotConfigured -> "REST API URL and key must be configured before upload."
                    is RestUploadResult.Failure -> "REST upload failed: ${result.message}"
                    is RestUploadResult.Success -> {
                        val s = result.stats
                        "REST upload done. " +
                            "Moves: ${s.uploadedMoves}, Workouts: ${s.uploadedWorkouts}, " +
                            "HIIT: ${s.uploadedHiitWorkouts}, Templates: ${s.uploadedTemplates}, " +
                            "HIIT Templates: ${s.uploadedHiitTemplates}."
                    }
                }
            )
        }
    }

    fun pushAllMovesToRestApi() {
        runBusyTask {
            val result = withContext(Dispatchers.IO) { restApiSyncService.pushMoves(moveIds = null) }
            uiState = uiState.copy(
                statusMessage = when (result) {
                    RestApiResult.Success -> "All moves pushed to REST API successfully."
                    RestApiResult.NotConfigured -> "REST API URL and key must be configured."
                    is RestApiResult.Failure -> "Push moves failed: ${result.message}"
                }
            )
        }
    }

    fun resetRestApiCredentials() {
        viewModelScope.launch {
            credentialsEdited = true
            withContext(persistDispatcher) { syncSettingsStore.clearRestApiCredentials() }
            uiState = uiState.copy(
                restApiUrl = "",
                restApiKey = "",
                restWorkoutPostPath = SyncSettingsStore.DEFAULT_REST_WORKOUT_POST_PATH,
                statusMessage = "REST API credentials cleared."
            )
        }
    }

    // ── end REST API ─────────────────────────────────────────────────────────

    fun insertDefaultMoves() {
        runBusyTask {
            val result = withContext(Dispatchers.IO) { settingsDataService.insertDefaultMoves() }
            if (result.isSuccess) {
                val insertedCount = result.getOrDefault(0)
                uiState = uiState.copy(
                    statusMessage = if (insertedCount > 0) {
                        "Default moves inserted successfully."
                    } else {
                        "Moves already exist."
                    },
                    dataReloadVersion = uiState.dataReloadVersion + 1
                )
                reloadMoveCount()
            } else {
                uiState = uiState.copy(
                    statusMessage = "Failed to insert default moves: ${result.exceptionOrNull()?.message ?: "Unknown error"}"
                )
            }
        }
    }

    fun refreshMoveCount() {
        viewModelScope.launch { reloadMoveCount() }
    }

    // Suspend variant for flows that change move data: awaited inside the busy
    // block so hasMoves is already correct when isBusy clears.
    private suspend fun reloadMoveCount() {
        val hasMoves = withContext(Dispatchers.IO) { moveRepository.getMoveCount() > 0 }
        uiState = uiState.copy(hasMoves = hasMoves)
    }

    private suspend fun performSync(isAutomatic: Boolean) {
        val username = uiState.smbUsername.trim()
        val host = uiState.smbHost.trim()
        val folderName = uiState.smbFolderName.trim()
        val password = uiState.smbPassword
        if (username.isBlank() || host.isBlank() || folderName.isBlank() || password.isBlank()) {
            uiState = uiState.copy(
                smbUsernameError = if (username.isBlank()) "Username is required for network sync." else null,
                smbHostError = if (host.isBlank()) "Host is required for network sync." else null,
                smbFolderNameError = if (folderName.isBlank()) "Folder name is required for network sync." else null,
                smbPasswordError = if (password.isBlank()) "Password is required for network sync." else null,
                syncWarningMessage = if (isAutomatic) {
                    "Auto-sync skipped: SMB username, host, folder name, or password is missing."
                } else {
                    null
                },
                showSyncRetry = isAutomatic
            )
            return
        }

        val syncResult = withContext(Dispatchers.IO) {
            smbSyncService.syncBackupXml(
                username = username,
                host = host,
                folderName = folderName,
                password = password
            )
        }

        when (syncResult) {
            is NetworkSyncResult.Success -> {
                withContext(persistDispatcher) {
                    syncSettingsStore.setLastSuccessfulSyncAt(syncResult.syncedAtMillis)
                }
                uiState = uiState.copy(
                    lastSuccessfulSyncAt = syncResult.syncedAtMillis,
                    syncWarningMessage = null,
                    showSyncRetry = false,
                    statusMessage = if (isAutomatic) {
                        "${uiState.statusMessage ?: "Done."} Auto-sync completed (${syncResult.remoteFileName})."
                    } else {
                        "Manual sync completed (${syncResult.remoteFileName})."
                    }
                )
            }

            is NetworkSyncResult.Failure -> {
                val warning = when (syncResult.reason) {
                    SyncFailureReason.AUTH -> "Network sync warning: authentication failed."
                    SyncFailureReason.ACCESS_DENIED -> "Network sync warning: access denied to target folder."
                    SyncFailureReason.DNS -> "Network sync warning: SMB host name could not be resolved."
                    SyncFailureReason.TIMEOUT -> "Network sync warning: connection timed out."
                    SyncFailureReason.UNREACHABLE -> "Network sync warning: target folder is unreachable."
                    SyncFailureReason.OTHER -> syncResult.message
                }
                uiState = uiState.copy(
                    syncWarningMessage = warning,
                    showSyncRetry = true,
                    statusMessage = if (isAutomatic) {
                        "${uiState.statusMessage ?: "Done."} Auto-sync finished with warning."
                    } else {
                        "Manual sync finished with warning."
                    }
                )
            }
        }
    }

    private fun getValidatedSmbCredentialsForImport(): SmbCredentials? {
        val username = uiState.smbUsername.trim()
        val host = uiState.smbHost.trim()
        val folderName = uiState.smbFolderName.trim()
        val password = uiState.smbPassword

        if (username.isBlank() || host.isBlank() || folderName.isBlank() || password.isBlank()) {
            uiState = uiState.copy(
                smbUsernameError = if (username.isBlank()) "Username is required for SMB import." else null,
                smbHostError = if (host.isBlank()) "Host is required for SMB import." else null,
                smbFolderNameError = if (folderName.isBlank()) "Folder name is required for SMB import." else null,
                smbPasswordError = if (password.isBlank()) "Password is required for SMB import." else null,
                statusMessage = "SMB import requires username, host, folder name, and password."
            )
            return null
        }

        return SmbCredentials(
            username = username,
            host = host,
            folderName = folderName,
            password = password
        )
    }

    private data class SmbCredentials(
        val username: String,
        val host: String,
        val folderName: String,
        val password: String
    )

    private fun SmbBackupImportItem.toOption(): SmbImportOption {
        return SmbImportOption(
            fileName = fileName,
            displayLabel = displayLabel
        )
    }


    private fun runBusyTask(block: suspend () -> Unit) {
        viewModelScope.launch {
            uiState = uiState.copy(isBusy = true)
            try {
                block()
            } finally {
                uiState = uiState.copy(isBusy = false)
            }
        }
    }
}


