package com.tripphoto.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** 앱 색 (남색 안) */
object AppColors {
    val Navy = Color(0xFF22395A)
    val Background = Color(0xFFF6F7F9)
    val Card = Color.White
    val CardBorder = Color(0xFFECEFF3)
    val Accent = Color(0xFFC8553D)       // 테라코타 포인트
    val ChipBg = Color(0xFFF1F4F8)
    val ChipBorder = Color(0xFFE1E7EE)
    val ChipText = Color(0xFF5A6878)
    val SubText = Color(0xFF6B7684)
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = AppColors.Navy,
            onPrimary = Color.White,
            secondary = AppColors.Accent,
            background = AppColors.Background,
            surface = Color.White,
            onSurface = Color(0xFF1F2933),
        ),
        content = content,
    )
}
