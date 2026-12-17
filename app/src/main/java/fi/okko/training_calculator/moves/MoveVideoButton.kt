package fi.okko.training_calculator.moves

import android.annotation.SuppressLint
import android.webkit.WebView
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import fi.okko.training_calculator.data.MoveItem
import fi.okko.training_calculator.data.videoLink
import fi.okko.training_calculator.data.watchUrl
import fi.okko.training_calculator.data.youtubeId

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun MoveVideoButton(move: MoveItem) {
    val id = remember(move) { youtubeId(move.videoLink) } ?: return
    var open by remember(move.id, id) { mutableStateOf(false) }
    TextButton(onClick = { open = true }) { Text("Show video") }
    if (!open) return

    val handler = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(move.name) },
        text = {
            AndroidView(
                modifier = Modifier.fillMaxWidth().height(220.dp),
                factory = { context ->
                    WebView(context).apply {
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        // Supply the app identity as the embed referrer. Only a validated ID enters HTML.
                        loadDataWithBaseURL(
                            "https://${context.packageName}/",
                            """
                            <meta name="viewport" content="width=device-width, initial-scale=1">
                            <body style="margin:0">
                            <iframe width="100%" height="100%" style="border:0"
                                src="https://www.youtube-nocookie.com/embed/$id" allowfullscreen></iframe>
                            """.trimIndent(),
                            "text/html", "utf-8", null
                        )
                    }
                },
                onRelease = { it.destroy() }
            )
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Close") } },
        dismissButton = {
            TextButton(onClick = {
                open = false
                handler.openUri(watchUrl(id))
            }) { Text("Open in YouTube") }
        }
    )
}
