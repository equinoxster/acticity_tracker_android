package fi.okko.training_calculator.photos

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Surface
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import fi.okko.training_calculator.data.ProgressPhoto
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun PhotosContent(
    uiState: PhotosUiState,
    photoStorage: PhotoStorage,
    onPhotoCaptured: (File) -> Unit,
    onPhotoPicked: (Uri) -> Unit,
    onOpenFullscreen: (ProgressPhoto) -> Unit,
    onCloseFullscreen: () -> Unit,
    onRequestDelete: (ProgressPhoto) -> Unit,
    onCancelDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    var captureFile by remember { mutableStateOf<File?>(null) }
    var showSlideshow by remember { mutableStateOf(false) }
    val pickLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> uri?.let(onPhotoPicked) }
    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val file = captureFile
        captureFile = null
        if (success && file != null && file.exists()) {
            onPhotoCaptured(file)
        } else {
            file?.delete()
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(onClick = {
                val file = photoStorage.newCaptureFile()
                captureFile = file
                cameraLauncher.launch(photoStorage.captureUri(file))
            }) {
                Icon(Icons.Filled.AddAPhoto, contentDescription = null)
                Spacer(modifier = Modifier.size(8.dp))
                Text("Take photo")
            }
            OutlinedButton(onClick = {
                pickLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            }) {
                Icon(Icons.Filled.AddPhotoAlternate, contentDescription = null)
                Spacer(modifier = Modifier.size(8.dp))
                Text("Gallery")
            }
            OutlinedButton(
                onClick = { showSlideshow = true },
                enabled = uiState.photos.size >= 2
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                Spacer(modifier = Modifier.size(8.dp))
                Text("Play")
            }
            if (uiState.isBusy) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            }
        }
        uiState.statusMessage?.let {
            Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(modifier = Modifier.height(8.dp))

        if (uiState.photos.isEmpty()) {
            Text(
                "No progression photos yet. Take one to start your timeline.",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            return@Column
        }

        // Timeline: one bubble per calendar day, newest first; photos within a day ascending.
        val dayGroups = remember(uiState.photos) {
            uiState.photos
                .groupBy { dayKey(it.takenAtMillis) }
                .toList()
                .sortedByDescending { it.first }
                .map { (day, photos) -> day to photos.sortedBy { it.takenAtMillis } }
        }
        var expandedDays by remember(uiState.photos) {
            mutableStateOf(setOfNotNull(dayGroups.firstOrNull()?.first))
        }
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            dayGroups.forEach { (day, photos) ->
                item(key = day) {
                    val expanded = day in expandedDays
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    expandedDays = if (expanded) expandedDays - day else expandedDays + day
                                }
                                .padding(vertical = 4.dp)
                        ) {
                            DateBubble(millis = photos.first().takenAtMillis, selected = expanded)
                            Column {
                                Text(
                                    formatPhotoDate(photos.first().takenAtMillis),
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    if (photos.size == 1) "1 photo" else "${photos.size} photos",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                        AnimatedVisibility(
                            visible = expanded,
                            enter = expandVertically(),
                            exit = shrinkVertically()
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                photos.chunked(3).forEach { rowPhotos ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        rowPhotos.forEach { photo ->
                                            Box(modifier = Modifier.weight(1f)) {
                                                PhotoThumb(
                                                    photo = photo,
                                                    file = photoStorage.fileFor(photo.fileName),
                                                    onClick = { onOpenFullscreen(photo) }
                                                )
                                            }
                                        }
                                        repeat(3 - rowPhotos.size) {
                                            Box(modifier = Modifier.weight(1f)) {}
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSlideshow) {
        SlideshowDialog(
            photos = remember(uiState.photos) { uiState.photos.sortedBy { it.takenAtMillis } },
            photoStorage = photoStorage,
            onClose = { showSlideshow = false }
        )
    }

    uiState.fullscreen?.let { photo ->
        Dialog(onDismissRequest = onCloseFullscreen) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val bitmap by produceState<Bitmap?>(null, photo.localId) {
                    value = withContext(Dispatchers.IO) {
                        BitmapFactory.decodeFile(photoStorage.fileFor(photo.fileName).absolutePath)
                    }
                }
                bitmap?.let {
                    Image(
                        bitmap = it.asImageBitmap(),
                        contentDescription = "Progress photo",
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Text(
                    formatPhotoDate(photo.takenAtMillis),
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { onRequestDelete(photo) }) {
                        Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                    Button(onClick = onCloseFullscreen) { Text("Close") }
                }
            }
        }
    }

    uiState.pendingDelete?.let { photo ->
        AlertDialog(
            onDismissRequest = onCancelDelete,
            title = { Text("Delete photo?") },
            text = {
                Text(
                    if (photo.serverId != null) {
                        "The photo from ${formatPhotoDate(photo.takenAtMillis)} is removed from the server and all devices."
                    } else {
                        "This photo was never uploaded and will be removed from this device."
                    }
                )
            },
            confirmButton = { TextButton(onClick = onConfirmDelete) { Text("Delete") } },
            dismissButton = { TextButton(onClick = onCancelDelete) { Text("Cancel") } }
        )
    }
}

@Composable
private fun PhotoThumb(photo: ProgressPhoto, file: File, onClick: () -> Unit) {
    val thumb by produceState<Bitmap?>(null, photo.localId) {
        value = withContext(Dispatchers.IO) {
            if (!file.exists()) return@withContext null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 512 || bounds.outHeight / (sample * 2) >= 512) {
                sample *= 2
            }
            BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clickable(onClick = onClick)
    ) {
        thumb?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = "Progress photo thumbnail",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        if (photo.pendingUpload) {
            Icon(
                Icons.Filled.CloudUpload,
                contentDescription = "Waiting for upload",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(18.dp)
            )
        }
    }
}

@Composable
private fun DateBubble(millis: Long, selected: Boolean) {
    Surface(
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.size(52.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(SimpleDateFormat("d", Locale.getDefault()).format(Date(millis)),
                style = MaterialTheme.typography.titleMedium)
            Text(SimpleDateFormat("MMM", Locale.getDefault()).format(Date(millis)),
                style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** Fullscreen chronological auto-play (~1 s/photo); tap the image to pause. */
@Composable
private fun SlideshowDialog(
    photos: List<ProgressPhoto>,
    photoStorage: PhotoStorage,
    onClose: () -> Unit
) {
    var index by remember { mutableStateOf(0) }
    var playing by remember { mutableStateOf(true) }
    androidx.compose.runtime.LaunchedEffect(playing, index) {
        if (playing && photos.size > 1) {
            kotlinx.coroutines.delay(1000)
            index = (index + 1) % photos.size
        }
    }
    Dialog(onDismissRequest = onClose) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Crossfade(targetState = index, label = "slideshow") { i ->
                val photo = photos[i]
                val bitmap by produceState<Bitmap?>(null, photo.localId) {
                    value = withContext(Dispatchers.IO) {
                        BitmapFactory.decodeFile(photoStorage.fileFor(photo.fileName).absolutePath)
                    }
                }
                bitmap?.let {
                    Image(
                        bitmap = it.asImageBitmap(),
                        contentDescription = "Slideshow photo",
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { playing = !playing }
                    )
                }
            }
            Text(
                "${formatPhotoDate(photos[index].takenAtMillis)} · ${index + 1}/${photos.size}" +
                    if (playing) "" else " · paused",
                color = MaterialTheme.colorScheme.onPrimary
            )
            Button(onClick = onClose) { Text("Close") }
        }
    }
}

private fun dayKey(millis: Long): String =
    SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))

private fun formatPhotoDate(millis: Long): String =
    SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(millis))
