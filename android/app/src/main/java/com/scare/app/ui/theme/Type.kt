package com.scare.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Noto Sans KR is not bundled. Use the platform fallback without downloading font binaries.
val ScareHeadingLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold,
    fontSize = 28.sp, lineHeight = 39.2.sp, letterSpacing = 0.sp)
val ScareHeadingMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold,
    fontSize = 21.sp, lineHeight = 29.4.sp, letterSpacing = 0.sp)
val ScareBody = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal,
    fontSize = 14.sp, lineHeight = 19.6.sp, letterSpacing = 0.sp)
val ScareCaption = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal,
    fontSize = 12.sp, lineHeight = 16.8.sp, letterSpacing = 0.sp)

val Typography = Typography(
    displayLarge = ScareHeadingLarge, displayMedium = ScareHeadingLarge, displaySmall = ScareHeadingLarge,
    headlineLarge = ScareHeadingLarge, headlineMedium = ScareHeadingMedium, headlineSmall = ScareHeadingMedium,
    titleLarge = ScareHeadingMedium, titleMedium = ScareHeadingMedium,
    titleSmall = ScareBody.copy(fontWeight = FontWeight.Medium),
    bodyLarge = ScareBody, bodyMedium = ScareBody, bodySmall = ScareCaption,
    labelLarge = ScareBody.copy(fontSize = 16.sp, lineHeight = 22.4.sp, fontWeight = FontWeight.Bold),
    labelMedium = ScareCaption, labelSmall = ScareCaption
)
