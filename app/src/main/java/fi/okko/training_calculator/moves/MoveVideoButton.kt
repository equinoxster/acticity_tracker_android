package fi.okko.training_calculator.moves

import android.annotation.SuppressLint
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import fi.okko.training_calculator.data.MoveItem
import fi.okko.training_calculator.data.videoLink
import fi.okko.training_calculator.data.watchUrl
import fi.okko.training_calculator.data.youtubeId
import kotlinx.coroutines.delay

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
        text = { key(id) { YouTubePlayer(id) } },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Close") } },
        dismissButton = {
            TextButton(onClick = {
                open = false
                handler.openUri(watchUrl(id))
            }) { Text("Open in YouTube") }
        }
    )
}

private enum class PlayerState { Loading, Visible, Failed }

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun YouTubePlayer(id: String) {
    var attempt by remember { mutableIntStateOf(0) }
    key(attempt) {
        var state by remember { mutableStateOf(PlayerState.Loading) }
        LaunchedEffect(state) {
            if (state == PlayerState.Loading) {
                delay(15_000)
                state = PlayerState.Failed
            }
        }

        Box(Modifier.fillMaxWidth().height(220.dp), contentAlignment = Alignment.Center) {
            if (state == PlayerState.Failed) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Couldn’t load the video. Check your connection or open it in YouTube.")
                    TextButton(onClick = { attempt++ }) { Text("Retry") }
                }
            } else {
                AndroidView(
                    modifier = Modifier.matchParentSize(),
                    factory = { context ->
                        WebView(context).apply {
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            webChromeClient = WebChromeClient()
                            webViewClient = object : WebViewClient() {
                                override fun onPageCommitVisible(view: WebView, url: String) {
                                    if (state == PlayerState.Loading) state = PlayerState.Visible
                                }

                                override fun onReceivedError(
                                    view: WebView, request: WebResourceRequest, error: WebResourceError
                                ) {
                                    if (request.isForMainFrame) state = PlayerState.Failed
                                }

                                override fun onReceivedHttpError(
                                    view: WebView, request: WebResourceRequest, response: WebResourceResponse
                                ) {
                                    if (request.isForMainFrame) state = PlayerState.Failed
                                }
                            }
                            // YouTube requires an app referrer when loading the embed directly.
                            loadUrl(
                                "https://www.youtube.com/embed/$id?playsinline=1",
                                mapOf("Referer" to "https://${context.packageName}/")
                            )
                        }
                    },
                    onRelease = { it.destroy() }
                )
                if (state == PlayerState.Loading) CircularProgressIndicator()
            }
        }
    }
}
