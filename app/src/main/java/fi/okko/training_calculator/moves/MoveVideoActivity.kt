package fi.okko.training_calculator.moves

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.PlayerConstants.PlayerError
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.PlayerConstants.PlayerState
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.YouTubePlayer
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.listeners.AbstractYouTubePlayerListener
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.options.IFramePlayerOptions
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.views.YouTubePlayerView
import fi.okko.training_calculator.R
import fi.okko.training_calculator.data.watchUrl
import fi.okko.training_calculator.data.youtubeId
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MoveVideoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = youtubeId(intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()) ?: return finish()
        setContentView(R.layout.move_video)
        findViewById<TextView>(R.id.video_title).text = intent.getStringExtra(Intent.EXTRA_TITLE)
        val player = findViewById<YouTubePlayerView>(R.id.video_player)
        val status = findViewById<TextView>(R.id.video_status)
        val retry = findViewById<Button>(R.id.video_retry)
        retry.setOnClickListener { recreate() }
        findViewById<Button>(R.id.video_close).setOnClickListener { finish() }
        findViewById<Button>(R.id.video_external).setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, watchUrl(id).toUri()))
        }

        fun showError(message: String) {
            status.text = message
            status.isVisible = true
            retry.isVisible = true
        }

        // A loaded document does not imply YouTube has prepared a playable video.
        val timeout = lifecycleScope.launch {
            delay(20_000)
            showError(getString(R.string.video_timeout))
        }
        lifecycle.addObserver(player)
        val options = IFramePlayerOptions.Builder(this).controls(1).fullscreen(0).build()
        player.initialize(object : AbstractYouTubePlayerListener() {
            override fun onReady(youTubePlayer: YouTubePlayer) {
                youTubePlayer.cueVideo(id, 0f)
            }

            override fun onStateChange(youTubePlayer: YouTubePlayer, state: PlayerState) {
                if (state == PlayerState.VIDEO_CUED || state == PlayerState.PLAYING) {
                    timeout.cancel()
                    status.isVisible = false
                    retry.isVisible = false
                }
            }

            override fun onError(youTubePlayer: YouTubePlayer, error: PlayerError) {
                timeout.cancel()
                showError(
                    if (error == PlayerError.VIDEO_NOT_PLAYABLE_IN_EMBEDDED_PLAYER) {
                        getString(R.string.video_restricted)
                    } else getString(R.string.video_error, error.name)
                )
            }
        }, options)
    }
}
