package com.tapread.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val Light = lightColorScheme(
    primary = Color(0xFF1B4965), secondary = Color(0xFFF9A03F), tertiary = Color(0xFF5FA8D3),
    background = Color(0xFFFBF7EF), surface = Color(0xFFFFFDF8),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF9CC9E8), secondary = Color(0xFFF9A03F), tertiary = Color(0xFF5FA8D3),
    background = Color(0xFF14181F), surface = Color(0xFF1C222B),
)

@Composable
fun TapReadTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val scheme = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val ctx = LocalContext.current
        if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
    } else if (dark) Dark else Light
    MaterialTheme(colorScheme = scheme, content = content)
}
