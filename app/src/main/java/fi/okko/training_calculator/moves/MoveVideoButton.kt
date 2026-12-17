package fi.okko.training_calculator.moves

import android.content.Intent
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import fi.okko.training_calculator.data.MoveItem
import fi.okko.training_calculator.data.videoLink
import fi.okko.training_calculator.data.watchUrl
import fi.okko.training_calculator.data.youtubeId

@Composable
internal fun MoveVideoButton(move: MoveItem) {
    val id = remember(move) { youtubeId(move.videoLink) } ?: return
    val context = LocalContext.current
    TextButton(onClick = {
        context.startActivity(
            Intent(context, MoveVideoActivity::class.java)
                .putExtra(Intent.EXTRA_TITLE, move.name)
                .putExtra(Intent.EXTRA_TEXT, watchUrl(id))
        )
    }) { Text("Show video") }
}
