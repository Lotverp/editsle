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
    windowBg = Color(0xFF0F172A),
    textPrimary = Color(0xFFF1F5F9),
    buttonBg = Color(0xFF1E293B),
    buttonBorder = Color(0xFF334155),
    tabInactiveBg = Color(0xFF1E293B),
    tabSelectedBg = Color(0xFF0F172A),
    paneBorder = Color(0xFF334155),
    inputBg = Color(0xFF0F172A),
    hexHeaderBg = Color(0xFF1E293B),
    hexHeaderText = Color(0xFF94A3B8),
    changedCellBg = Color(0xFF14532D),
    changedCellFg = Color(0xFFDCFCE7),
    selectedCellBg = Color(0xFF1E3A8A),
    selectedCellBorder = Color(0xFF60A5FA),
    searchMatchBg = Color(0xFF713F12),
    searchActiveBorder = Color(0xFFFACC15),
    logBg = Color(0xFF1E293B),
    logDefault = Color(0xFFCBD5E1),
    logTx = Color(0xFF60A5FA),
    logRx = Color(0xFF4ADE80),
    logPsc = Color(0xFFFBBF24),
    logError = Color(0xFFF87171),
    protectionGridBg = Color(0xFF0F172A),
    protectionCellBorder = Color(0xFF334155),
    protectionLabelFg = Color(0xFF94A3B8),
    writableGreen = Color(0xFF4ADE80),
    pendingAmber = Color(0xFFFBBF24),
    protectedRed = Color(0xFFF87171),
    pscOkGreen = Color(0xFF4ADE80),
)

private val LightExtended = SleExtendedColors(
    windowBg = Color(0xFFF1F5F9),
    textPrimary = Color(0xFF0F172A),
    buttonBg = Color(0xFFFFFFFF),
    buttonBorder = Color(0xFFCBD5E1),
    tabInactiveBg = Color(0xFFF8FAFC),
    tabSelectedBg = Color(0xFFFFFFFF),
    paneBorder = Color(0xFFE2E8F0),
    inputBg = Color(0xFFFFFFFF),
    hexHeaderBg = Color(0xFFF8FAFC),
    hexHeaderText = Color(0xFF64748B),
    changedCellBg = Color(0xFFBBF7D0),
    changedCellFg = Color(0xFF14532D),
    selectedCellBg = Color(0xFFBFDBFE),
    selectedCellBorder = Color(0xFF3B82F6),
    searchMatchBg = Color(0xFFFEF08A),
    searchActiveBorder = Color(0xFFEAB308),
    logBg = Color(0xFFFFFFFF),
    logDefault = Color(0xFF334155),
    logTx = Color(0xFF1D4ED8),
    logRx = Color(0xFF15803D),
    logPsc = Color(0xFFB45309),
    logError = Color(0xFFDC2626),
    protectionGridBg = Color(0xFFF8FAFC),
    protectionCellBorder = Color(0xFFE2E8F0),
    protectionLabelFg = Color(0xFF475569),
    writableGreen = Color(0xFF16A34A),
    pendingAmber = Color(0xFFD97706),
    protectedRed = Color(0xFFDC2626),
    pscOkGreen = Color(0xFF16A34A),
)

val LocalSleColors = staticCompositionLocalOf { DarkExtended }

private val DarkMaterialColors = darkColorScheme(
    primary = Color(0xFF3B82F6),
    onPrimary = Color.White,
    background = Color(0xFF0F172A),
    surface = Color(0xFF1E293B),
    surfaceVariant = Color(0xFF334155),
    onBackground = Color(0xFFF1F5F9),
    onSurface = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF334155),
    error = Color(0xFFF87171),
)

private val LightMaterialColors = lightColorScheme(
    primary = Color(0xFF1565C0),
    onPrimary = Color.White,
    background = Color(0xFFF1F5F9),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFF8FAFC),
    onBackground = Color(0xFF0F172A),
    onSurface = Color(0xFF0F172A),
    onSurfaceVariant = Color(0xFF64748B),
    outline = Color(0xFFE2E8F0),
    error = Color(0xFFDC2626),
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
