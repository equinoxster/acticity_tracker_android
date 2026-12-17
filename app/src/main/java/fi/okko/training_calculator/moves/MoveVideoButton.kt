package fi.okko.training_calculator.moves

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ProgressBar
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import fi.okko.training_calculator.data.MoveItem
import fi.okko.training_calculator.data.videoLink
import fi.okko.training_calculator.data.watchUrl
import fi.okko.training_calculator.data.youtubeId
import kotlin.math.roundToInt

@Composable
internal fun MoveVideoButton(move: MoveItem) {
    val id = remember(move) { youtubeId(move.videoLink) } ?: return
    var open by remember(move.id, id) { mutableStateOf(false) }
    TextButton(onClick = { open = true }) { Text("Show video") }
    if (!open) return

    val context = LocalContext.current
    val handler = LocalUriHandler.current
    DisposableEffect(context, id, move.name) {
        val player = VideoFrame(context, id)
        val dialog = AlertDialog.Builder(context)
            .setTitle(move.name)
            .setView(player)
            .setPositiveButton("Close", null)
            .setNegativeButton("Open in YouTube") { _, _ -> handler.openUri(watchUrl(id)) }
            .setOnDismissListener { open = false }
            .create()

        // Keep the video surface in the native window hierarchy, outside Compose's draw layers.
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
        dialog.show()
        player.load()
        onDispose {
            dialog.setOnDismissListener(null)
            dialog.dismiss()
            player.release()
        }
    }
}

private class VideoFrame(context: Context, private val id: String) : FrameLayout(context) {
    private val loading = ProgressBar(context)
    private val retry = Button(context).apply {
        text = "Couldn’t load video. Retry"
        setOnClickListener { load() }
    }
    private var browser: WebView? = null
    private val timeout = Runnable { failed() }

    init {
        minimumHeight = (220 * resources.displayMetrics.density).roundToInt()
        addView(loading, LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
        addView(retry, LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun load() {
        release()
        retry.visibility = View.GONE
        loading.visibility = View.VISIBLE
        val web = WebView(context)
        browser = web
        web.settings.apply {
            allowFileAccess = false
            allowContentAccess = false
            javaScriptEnabled = true
            domStorageEnabled = true
        }
        web.webChromeClient = WebChromeClient()
        web.webViewClient = object : WebViewClient() {
            override fun onPageCommitVisible(view: WebView, url: String) {
                if (view !== browser) return
                removeCallbacks(timeout)
                loading.visibility = View.GONE
            }

            override fun onReceivedError(
                view: WebView, request: WebResourceRequest, error: WebResourceError
            ) {
                if (view === browser && request.isForMainFrame) failed()
            }

            override fun onReceivedHttpError(
                view: WebView, request: WebResourceRequest, response: WebResourceResponse
            ) {
                if (view === browser && request.isForMainFrame) failed()
            }
        }
        addView(web, 0, LayoutParams(MATCH_PARENT, MATCH_PARENT))
        postDelayed(timeout, 15_000)
        web.loadUrl(
            "https://www.youtube.com/embed/$id?playsinline=1",
            mapOf("Referer" to "https://${context.packageName}/")
        )
    }

    private fun failed() {
        release()
        loading.visibility = View.GONE
        retry.visibility = View.VISIBLE
    }

    fun release() {
        removeCallbacks(timeout)
        val web = browser ?: return
        browser = null
        removeView(web)
        web.destroy()
    }
}
