package fi.okko.training_calculator.photos

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.okko.training_calculator.data.PhotoRepository
import fi.okko.training_calculator.data.ProgressPhoto
import fi.okko.training_calculator.sync.PhotosApiClient
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PhotosUiState(
    val photos: List<ProgressPhoto> = emptyList(),
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val fullscreen: ProgressPhoto? = null,
    val pendingDelete: ProgressPhoto? = null
)

class PhotosViewModel(
    private val photoRepository: PhotoRepository,
    private val photosApiClient: PhotosApiClient,
    private val photoStorage: PhotoStorage
) : ViewModel() {

    var uiState by mutableStateOf(PhotosUiState())
        private set

    /** Local list first, then reconcile against the server (source of truth). */
    fun refresh() {
        viewModelScope.launch {
            val local = withContext(Dispatchers.IO) { photoRepository.list() }
            uiState = uiState.copy(photos = local, isBusy = photosApiClient.isConfigured())
            if (!photosApiClient.isConfigured()) return@launch

            val message = withContext(Dispatchers.IO) { reconcileWithServer() }
            val updated = withContext(Dispatchers.IO) { photoRepository.list() }
            uiState = uiState.copy(photos = updated, isBusy = false, statusMessage = message)
        }
    }

    fun retryPending() {
        if (!photosApiClient.isConfigured()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { uploadPending() }
            val updated = withContext(Dispatchers.IO) { photoRepository.list() }
            uiState = uiState.copy(photos = updated)
        }
    }

    /** Called after the system camera wrote [file]; processes, indexes, uploads. */
    fun onPhotoCaptured(file: File) {
        viewModelScope.launch {
            uiState = uiState.copy(isBusy = true, statusMessage = null)
            withContext(Dispatchers.IO) {
                PhotoProcessor.downscaleJpeg(file)
                val localId = photoRepository.insert(
                    takenAtMillis = System.currentTimeMillis(),
                    fileName = file.name,
                    serverId = null,
                    pendingUpload = true
                )
                val photo = photoRepository.list().firstOrNull { it.localId == localId }
                if (photo != null) tryUpload(photo)
            }
            val updated = withContext(Dispatchers.IO) { photoRepository.list() }
            val stillPending = updated.any { it.pendingUpload }
            uiState = uiState.copy(
                photos = updated,
                isBusy = false,
                statusMessage = if (stillPending) "Saved locally — will upload when the server is reachable." else null
            )
        }
    }

    fun requestDelete(photo: ProgressPhoto) {
        uiState = uiState.copy(pendingDelete = photo)
    }

    fun cancelDelete() {
        uiState = uiState.copy(pendingDelete = null)
    }

    fun confirmDelete() {
        val photo = uiState.pendingDelete ?: return
        viewModelScope.launch {
            val message = withContext(Dispatchers.IO) {
                if (photo.serverId != null) {
                    val result = photosApiClient.delete(photo.serverId)
                    if (result.isFailure) {
                        return@withContext "Delete failed: ${result.exceptionOrNull()?.message}"
                    }
                }
                photoRepository.deleteByLocalId(photo.localId)
                photoStorage.fileFor(photo.fileName).delete()
                null
            }
            val updated = withContext(Dispatchers.IO) { photoRepository.list() }
            uiState = uiState.copy(
                photos = updated,
                pendingDelete = null,
                fullscreen = null,
                statusMessage = message
            )
        }
    }

    fun openFullscreen(photo: ProgressPhoto) {
        uiState = uiState.copy(fullscreen = photo)
    }

    fun closeFullscreen() {
        uiState = uiState.copy(fullscreen = null)
    }

    /** IO thread. Returns a status message or null. */
    private fun reconcileWithServer(): String? {
        uploadPending()
        val remote = photosApiClient.list().getOrElse { return "Sync failed: ${it.message}" }
        val remoteIds = remote.map { it.id }.toSet()
        val known = photoRepository.knownServerIds()

        // Download photos other devices uploaded.
        remote.filter { it.id !in known }.forEach { r ->
            val name = "server_${r.id}.jpg"
            val dest = photoStorage.fileFor(name)
            if (photosApiClient.download(r.id, dest).isSuccess) {
                photoRepository.insert(
                    takenAtMillis = r.takenAt,
                    fileName = name,
                    serverId = r.id,
                    pendingUpload = false
                )
            }
        }

        // Drop local rows whose server copy was deleted elsewhere (uploaded ones only).
        photoRepository.list()
            .filter { !it.pendingUpload && it.serverId != null && it.serverId !in remoteIds }
            .forEach {
                photoRepository.deleteByLocalId(it.localId)
                photoStorage.fileFor(it.fileName).delete()
            }
        return null
    }

    /** IO thread. */
    private fun uploadPending() {
        photoRepository.pendingUploads().forEach { tryUpload(it) }
    }

    /** IO thread. */
    private fun tryUpload(photo: ProgressPhoto) {
        val file = photoStorage.fileFor(photo.fileName)
        if (!file.exists()) {
            photoRepository.deleteByLocalId(photo.localId)
            return
        }
        photosApiClient.upload(photo.takenAtMillis, file).onSuccess { remote ->
            photoRepository.markUploaded(photo.localId, remote.id)
        }
    }
}
