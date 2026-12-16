package fi.okko.training_calculator.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp

@Composable
fun TrainingBanner(eyebrow: String, title: String, detail: String) {
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).drawBehind {
            val w = size.width
            val h = size.height
            drawRect(Brush.linearGradient(listOf(Color(0xFF342876), Color(0xFF8875EF), Color(0xFFFFAA94))))
            val sun = Offset(w * .81f, h * .37f)
            val radius = minOf(w * .088f, h * .22f)
            drawCircle(Color(0x33FFE0BC), radius * 1.32f, sun)
            drawCircle(Color(0xFFFFD29C), radius, sun)

            fun ridge(color: Color, vararg points: Pair<Float, Float>) {
                val path = Path().apply {
                    moveTo(0f, h)
                    points.forEach { (x, y) -> lineTo(w * x, h * y) }
                    lineTo(w, h)
                    close()
                }
                drawPath(path, color)
            }
            ridge(Color(0xFF6958BC), .3f to .7f, .62f to .39f, .73f to .57f,
                .79f to .5f, .84f to .56f, .96f to .31f, 1f to .4f)
            ridge(Color(0xFF44388E), .2f to .8f, .68f to .52f, .81f to .75f, 1f to .48f)
            ridge(Color(0xFF201D55), .1f to .65f, .63f to .92f, .77f to .8f,
                .88f to .76f, 1f to .62f)
            drawRect(Brush.horizontalGradient(0f to Color(0xFF201C58),
                .54f to Color(0xED302666), .79f to Color.Transparent))
        }.padding(20.dp)
    ) {
        Column(Modifier.fillMaxWidth(.7f)) {
            Text(eyebrow, color = Color(0xFFD4CBFF), style = MaterialTheme.typography.labelMedium)
            Text(title, Modifier.padding(vertical = 5.dp), color = Color.White,
                style = MaterialTheme.typography.headlineSmall)
            Text(detail, color = Color(0xFFEEECFF), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
