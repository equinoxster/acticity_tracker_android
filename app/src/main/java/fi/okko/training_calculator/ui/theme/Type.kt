package fi.okko.training_calculator.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private fun heading(size: Int, line: Int) = TextStyle(
    fontWeight = FontWeight.Bold,
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = (-0.4).sp
)

val Typography = Typography(
    headlineMedium = heading(29, 36),
    headlineSmall = heading(25, 32),
    titleLarge = heading(21, 28),
    titleMedium = heading(17, 24),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp)
)
