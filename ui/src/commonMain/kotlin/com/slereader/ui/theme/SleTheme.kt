package com.slereader.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.slereader.ui.platform.AppThemeMode

@Immutable
data class SleExtendedColors(
    val windowBg: Color,
    val textPrimary: Color,
    val buttonBg: Color,
    val buttonBorder: Color,
    val tabInactiveBg: Color,
    val tabSelectedBg: Color,
    val paneBorder: Color,
    val inputBg: Color,
    val hexHeaderBg: Color,
    val hexHeaderText: Color,
    val changedCellBg: Color,
    val changedCellFg: Color,
    val selectedCellBg: Color,
    val selectedCellBorder: Color,
    val searchMatchBg: Color,
    val searchActiveBorder: Color,
    val logBg: Color,
    val logDefault: Color,
    val logTx: Color,
    val logRx: Color,
    val logPsc: Color,
    val logError: Color,
    val protectionGridBg: Color,
    val protectionCellBorder: Color,
    val protectionLabelFg: Color,
    val writableGreen: Color,
    val pendingAmber: Color,
    val protectedRed: Color,
    val pscOkGreen: Color,
)

private val DarkExtended = SleExtendedColors(
    windowBg = Color(0xFF2B2B2B),
    textPrimary = Color(0xFFF0F0F0),
    buttonBg = Color(0xFF3A3A3A),
    buttonBorder = Color(0xFF555555),
    tabInactiveBg = Color(0xFF3A3A3A),
    tabSelectedBg = Color(0xFF2B2B2B),
    paneBorder = Color(0xFF555555),
    inputBg = Color(0xFF1E1E1E),
    hexHeaderBg = Color(0xFF3A3A3A),
    hexHeaderText = Color(0xFFF0F0F0),
    changedCellBg = Color(0xFFC8FFDA),
    changedCellFg = Color(0xFF000000),
    selectedCellBg = Color(0xFF284B78),
    selectedCellBorder = Color(0xFF5AB0FF),
    searchMatchBg = Color(0xFF5C4A16),
    searchActiveBorder = Color(0xFFFFC107),
    logBg = Color(0xFF000000),
    logDefault = Color(0xFF00FF66),
    logTx = Color(0xFF4AA3FF),
    logRx = Color(0xFF00FF66),
    logPsc = Color(0xFFFFA640),
    logError = Color(0xFFFF3C3C),
    protectionGridBg = Color(0xFF242424),
    protectionCellBorder = Color(0xFF444444),
    protectionLabelFg = Color(0xFFB8B8B8),
    writableGreen = Color(0xFF7DFF7D),
    pendingAmber = Color(0xFFFFA640),
    protectedRed = Color(0xFFFF4D4D),
    pscOkGreen = Color(0xFF00E600),
)

private val LightExtended = SleExtendedColors(
    windowBg = Color(0xFFEEEEEE),
    textPrimary = Color(0xFF202020),
    buttonBg = Color(0xFFFDFDFD),
    buttonBorder = Color(0xFFB8B8B8),
    tabInactiveBg = Color(0xFFD6D6D6),
    tabSelectedBg = Color(0xFFFFFFFF),
    paneBorder = Color(0xFFB8B8B8),
    inputBg = Color(0xFFFFFFFF),
    hexHeaderBg = Color(0xFFE8E8E8),
    hexHeaderText = Color(0xFF202020),
    changedCellBg = Color(0xFFC8FFDA),
    changedCellFg = Color(0xFF000000),
    selectedCellBg = Color(0xFFD0E7FF),
    selectedCellBorder = Color(0xFF0077CC),
    searchMatchBg = Color(0xFFFFF0A8),
    searchActiveBorder = Color(0xFFE68A00),
    logBg = Color(0xFF1F1F1F),
    logDefault = Color(0xFFE6E6E6),
    logTx = Color(0xFF6BB6FF),
    logRx = Color(0xFF5CFF89),
    logPsc = Color(0xFFFFB75A),
    logError = Color(0xFFFF5C5C),
    protectionGridBg = Color(0xFF2A2A2A),
    protectionCellBorder = Color(0xFF444444),
    protectionLabelFg = Color(0xFFB8B8B8),
    writableGreen = Color(0xFF7DFF7D),
    pendingAmber = Color(0xFFFFA640),
    protectedRed = Color(0xFFFF4D4D),
    pscOkGreen = Color(0xFF00E600),
)

val LocalSleColors = staticCompositionLocalOf { DarkExtended }

private val DarkMaterialColors = darkColorScheme(
    primary = Color(0xFF4AA3FF),
    onPrimary = Color.White,
    background = Color(0xFF2B2B2B),
    surface = Color(0xFF2B2B2B),
    surfaceVariant = Color(0xFF3A3A3A),
    onBackground = Color(0xFFF0F0F0),
    onSurface = Color(0xFFF0F0F0),
    onSurfaceVariant = Color(0xFFD0D0D0),
    outline = Color(0xFF555555),
    error = Color(0xFFFF4D4D),
)

private val LightMaterialColors = lightColorScheme(
    primary = Color(0xFF0077CC),
    onPrimary = Color.White,
    background = Color(0xFFEEEEEE),
    surface = Color(0xFFFDFDFD),
    surfaceVariant = Color(0xFFE8E8E8),
    onBackground = Color(0xFF202020),
    onSurface = Color(0xFF202020),
    onSurfaceVariant = Color(0xFF444444),
    outline = Color(0xFFB8B8B8),
    error = Color(0xFFD32F2F),
)

@Composable
fun SleTheme(
    themeMode: AppThemeMode,
    content: @Composable () -> Unit,
) {
    val isDark = themeMode == AppThemeMode.DARK
    val materialScheme = if (isDark) DarkMaterialColors else LightMaterialColors
    val extended = if (isDark) DarkExtended else LightExtended

    CompositionLocalProvider(LocalSleColors provides extended) {
        MaterialTheme(
            colorScheme = materialScheme,
            content = content,
        )
    }
}
