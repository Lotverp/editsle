package com.slereader.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slereader.core.storage.I18nCatalog
import com.slereader.ui.platform.AppThemeMode
import com.slereader.ui.state.ReaderBackendMode
import com.slereader.ui.state.SleAppState
import com.slereader.ui.state.SleTab
import com.slereader.ui.theme.LocalSleColors
import kotlin.math.abs

private const val REPO_URL = "https://github.com/Lotverp/editsle"
private const val SPONSOR_URL = "https://buymeacoffee.com/lotverp"

@Composable
internal fun TopMenuBar(
    state: SleAppState,
    uiScale: Float,
    onUiScaleChange: (Float) -> Unit,
    onExitRequested: (() -> Unit)?,
) {
    val colors = LocalSleColors.current
    var fileExpanded by remember { mutableStateOf(false) }
    var settingsExpanded by remember { mutableStateOf(false) }
    var languageExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.windowBg)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box {
            MenuLabel(text = state.tr("menu.file"), onClick = { fileExpanded = true })
            DropdownMenu(expanded = fileExpanded, onDismissRequest = { fileExpanded = false }) {
                DropdownMenuItem(
                    text = { Text(state.tr("menu.import_bin")) },
                    onClick = {
                        fileExpanded = false
                        state.importBin()
                    },
                )
                DropdownMenuItem(
                    text = { Text(state.tr("menu.export_bin")) },
                    onClick = {
                        fileExpanded = false
                        state.exportBin()
                    },
                )
                if (onExitRequested != null) {
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text(state.tr("menu.exit")) },
                        onClick = {
                            fileExpanded = false
                            onExitRequested()
                        },
                    )
                }
            }
        }

        Box {
            MenuLabel(text = state.tr("menu.settings"), onClick = { settingsExpanded = true })
            DropdownMenu(expanded = settingsExpanded, onDismissRequest = { settingsExpanded = false }) {
                DropdownMenuItem(
                    text = { Text("${state.tr("menu.theme")}: ${state.tr("theme.light")}") },
                    onClick = {
                        settingsExpanded = false
                        state.setTheme(AppThemeMode.LIGHT)
                    },
                )
                DropdownMenuItem(
                    text = { Text("${state.tr("menu.theme")}: ${state.tr("theme.dark")}") },
                    onClick = {
                        settingsExpanded = false
                        state.setTheme(AppThemeMode.DARK)
                    },
                )
                HorizontalDivider()
                val uiScaleLabel = state.trOr("label.ui_scale", "UI Scale")
                listOf(1.0f to "100%", 1.15f to "115%", 1.30f to "130%").forEach { (scaleVal, label) ->
                    val selected = abs(uiScale - scaleVal) < 0.01f
                    DropdownMenuItem(
                        text = { Text(if (selected) "[x] $uiScaleLabel: $label" else "[ ] $uiScaleLabel: $label") },
                        onClick = {
                            settingsExpanded = false
                            onUiScaleChange(scaleVal)
                        },
                    )
                }
                if (state.platform.supportsReaderHardware) {
                    HorizontalDivider()
                    val isMock = state.backendMode == ReaderBackendMode.MOCK_SANDBOX
                    val mockLabel = state.trOr("menu.mock_reader", "Mock Reader (Safe Test)")
                    DropdownMenuItem(
                        text = { Text(if (isMock) "[x] $mockLabel" else "[ ] $mockLabel") },
                        onClick = {
                            settingsExpanded = false
                            state.switchBackendMode(
                                if (isMock) ReaderBackendMode.HARDWARE_PCSC else ReaderBackendMode.MOCK_SANDBOX,
                            )
                        },
                    )
                }
            }
        }

        Box {
            MenuLabel(
                text = "${state.tr("menu.language")} (${state.currentLanguage.uppercase()})",
                onClick = { languageExpanded = true },
            )
            DropdownMenu(expanded = languageExpanded, onDismissRequest = { languageExpanded = false }) {
                state.availableLanguages.forEach { code ->
                    val selected = code == state.currentLanguage
                    val label = I18nCatalog.displayName(code)
                    DropdownMenuItem(
                        text = { Text(if (selected) "[x] $label ($code)" else "[ ] $label ($code)") },
                        onClick = {
                            languageExpanded = false
                            state.setLanguage(code)
                        },
                    )
                }
            }
        }

        Spacer(Modifier.weight(1f))

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .background(Color(0xFFFFDD00), RoundedCornerShape(4.dp))
                    .border(1.dp, Color(0xFFD4B200), RoundedCornerShape(4.dp))
                    .clickable { state.openUrl(SPONSOR_URL) }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = state.trOr("msg.buy_me_coffee", "Buy me a coffee"),
                    color = Color(0xFF1A1A1A),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }

            Box(
                modifier = Modifier
                    .background(colors.buttonBg, RoundedCornerShape(4.dp))
                    .border(1.dp, colors.buttonBorder, RoundedCornerShape(4.dp))
                    .clickable { state.openUrl(REPO_URL) }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                GitHubOctocatIcon(
                    tint = colors.textPrimary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun GitHubOctocatIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val basePath = remember {
        PathParser().parsePathString(
            "M12 0.5C5.37 0.5 0 5.87 0 12.5C0 17.8 3.44 22.3 8.21 23.89C8.81 24 9.03 23.63 9.03 23.31C9.03 23.03 9.02 22.28 9.01 21.29C5.67 22.02 4.97 19.68 4.97 19.68C4.42 18.29 3.63 17.92 3.63 17.92C2.54 17.18 3.71 17.19 3.71 17.19C4.92 17.28 5.55 18.43 5.55 18.43C6.62 20.27 8.37 19.74 9.05 19.43C9.16 18.65 9.47 18.12 9.81 17.82C7.14 17.52 4.34 16.49 4.34 11.89C4.34 10.58 4.81 9.51 5.58 8.67C5.46 8.37 5.04 7.14 5.7 5.49C5.7 5.49 6.71 5.17 9 6.72C9.96 6.45 10.98 6.32 12 6.32C13.02 6.32 14.04 6.45 15 6.72C17.29 5.17 18.3 5.49 18.3 5.49C18.96 7.14 18.54 8.37 18.42 8.67C19.19 9.51 19.66 10.58 19.66 11.89C19.66 16.5 16.85 17.51 14.17 17.81C14.6 18.18 14.99 18.91 14.99 20.03C14.99 21.64 14.98 22.93 14.98 23.31C14.98 23.63 15.2 24.01 15.81 23.89C20.57 22.3 24 17.8 24 12.5C24 5.87 18.63 0.5 12 0.5Z",
        ).toPath()
    }
    Canvas(modifier = modifier) {
        val scaledPath = Path().apply {
            addPath(basePath)
            val matrix = Matrix().apply {
                scale(x = size.width / 24f, y = size.height / 24f)
            }
            transform(matrix)
        }
        drawPath(path = scaledPath, color = tint)
    }
}

@Composable
private fun MenuLabel(text: String, onClick: () -> Unit) {
    val colors = LocalSleColors.current
    Text(
        text = text,
        color = colors.textPrimary,
        fontSize = 15.sp,
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

@Composable
internal fun ReaderToolbar(
    state: SleAppState,
    isCompact: Boolean,
) {
    val session = state.sessionState
    val colors = LocalSleColors.current

    if (isCompact) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ReaderDropdownBox(
                    state = state,
                    modifier = Modifier.weight(1f),
                    minWidth = 120.dp,
                )
                if (!session.isConnected) {
                    SleButton(
                        text = state.tr("btn.search"),
                        onClick = { state.refreshReaders(interactive = true) },
                        enabled = !session.isBusy,
                    )
                } else {
                    SleButton(
                        text = state.tr("btn.disconnect"),
                        onClick = state::disconnectReader,
                        enabled = !session.isBusy,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!session.isConnected) {
                    SleButton(
                        text = state.tr("btn.connect"),
                        onClick = state::connectReader,
                        enabled = !session.isBusy && session.readers.isNotEmpty(),
                    )
                } else {
                    SleButton(
                        text = state.tr("btn.read"),
                        onClick = state::readCard,
                        enabled = !session.isBusy,
                    )
                }
                PscStatusLabel(state = state)
                Spacer(Modifier.weight(1f))
                if (session.isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                }
            }
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = state.tr("label.reader"),
                color = colors.textPrimary,
                fontSize = 15.sp,
            )

            ReaderDropdownBox(
                state = state,
                modifier = Modifier.weight(1f, fill = false),
                minWidth = 150.dp,
                maxWidth = 360.dp,
            )

            if (!session.isConnected) {
                SleButton(
                    text = state.tr("btn.search"),
                    onClick = { state.refreshReaders(interactive = true) },
                    enabled = !session.isBusy,
                )
                SleButton(
                    text = state.tr("btn.connect"),
                    onClick = state::connectReader,
                    enabled = !session.isBusy && session.readers.isNotEmpty(),
                )
            } else {
                SleButton(
                    text = state.tr("btn.disconnect"),
                    onClick = state::disconnectReader,
                    enabled = !session.isBusy,
                )
                SleButton(
                    text = state.tr("btn.read"),
                    onClick = state::readCard,
                    enabled = !session.isBusy,
                )
            }

            PscStatusLabel(state = state, modifier = Modifier.padding(start = 10.dp))

            Spacer(Modifier.weight(1f))

            if (session.isBusy) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            }
        }
    }
}

@Composable
private fun PscStatusLabel(
    state: SleAppState,
    modifier: Modifier = Modifier,
) {
    val session = state.sessionState
    val colors = LocalSleColors.current
    if (session.snapshot == null) return
    val (pscText, pscColor) = if (session.isAuthenticated) {
        state.tr("label.psc_state_logged") to colors.pscOkGreen
    } else {
        state.tr("label.psc_state_required") to colors.protectedRed
    }
    Text(
        text = pscText,
        color = pscColor,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

@Composable
private fun ReaderDropdownBox(
    state: SleAppState,
    modifier: Modifier = Modifier,
    minWidth: Dp = 180.dp,
    maxWidth: Dp = 420.dp,
) {
    val session = state.sessionState
    val colors = LocalSleColors.current
    var readerMenuExpanded by remember { mutableStateOf(false) }
    val canSelectReader = !session.isConnected && !session.isBusy

    LaunchedEffect(canSelectReader) {
        if (!canSelectReader) readerMenuExpanded = false
    }

    Box(modifier = modifier) {
        val selectorLabel = state.selectedReader?.name ?: state.tr("msg.no_readers")
        val isPlaceholder = state.selectedReader == null
        Row(
            modifier = Modifier
                .widthIn(min = minWidth, max = maxWidth)
                .fillMaxWidth()
                .height(38.dp)
                .alpha(if (canSelectReader) 1f else 0.45f)
                .background(colors.buttonBg, RoundedCornerShape(3.dp))
                .border(1.dp, colors.buttonBorder, RoundedCornerShape(3.dp))
                .clickable(enabled = canSelectReader) { readerMenuExpanded = !readerMenuExpanded }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = selectorLabel,
                color = if (isPlaceholder) colors.textPrimary.copy(alpha = 0.6f) else colors.textPrimary,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp),
            )
            Text("▼", color = colors.textPrimary, fontSize = 12.sp)
        }
        DropdownMenu(
            expanded = readerMenuExpanded,
            onDismissRequest = { readerMenuExpanded = false },
            containerColor = colors.buttonBg,
            modifier = Modifier.widthIn(min = minWidth, max = 460.dp),
        ) {
            if (session.readers.isEmpty()) {
                DropdownMenuItem(
                    text = {
                        Text(
                            text = state.tr("msg.no_readers"),
                            color = colors.textPrimary.copy(alpha = 0.6f),
                        )
                    },
                    enabled = false,
                    onClick = {},
                )
                HorizontalDivider(color = colors.paneBorder)
                DropdownMenuItem(
                    text = { Text(state.tr("btn.search"), color = colors.textPrimary) },
                    onClick = {
                        readerMenuExpanded = false
                        state.refreshReaders(interactive = true)
                    },
                )
            } else {
                session.readers.forEach { r ->
                    val isSelected = r == state.selectedReader
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = if (isSelected) "✓ ${r.name}" else "   ${r.name}",
                                color = colors.textPrimary,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        onClick = {
                            readerMenuExpanded = false
                            state.selectReader(r)
                        },
                    )
                }
            }
        }
    }
}

@Composable
internal fun MainTabBar(
    state: SleAppState,
    isCompact: Boolean,
    includeLogTab: Boolean = isCompact,
) {
    val colors = LocalSleColors.current
    val tabs = if (includeLogTab) {
        listOf(
            SleTab.CARD to state.tr("tab.card"),
            SleTab.CHIP_INFO to if (isCompact) "Info" else state.tr("tab.chipinfo"),
            SleTab.PROTECTION to if (isCompact) "Protect" else state.tr("tab.protection"),
            SleTab.LOG to "Log",
        )
    } else {
        listOf(
            SleTab.CARD to state.tr("tab.card"),
            SleTab.CHIP_INFO to state.tr("tab.chipinfo"),
            SleTab.PROTECTION to state.tr("tab.protection"),
        )
    }
    Row(
        modifier = if (isCompact) Modifier.fillMaxWidth() else Modifier,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        tabs.forEach { (tab, title) ->
            val selected = state.activeTab == tab
            Box(
                modifier = (if (isCompact) Modifier.weight(1f) else Modifier)
                    .background(if (selected) colors.tabSelectedBg else colors.tabInactiveBg)
                    .border(1.dp, colors.paneBorder)
                    .clickable { state.activeTab = tab }
                    .padding(horizontal = if (isCompact) 6.dp else 14.dp, vertical = if (isCompact) 9.dp else 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = title,
                    color = colors.textPrimary,
                    fontSize = if (isCompact) 14.sp else 15.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun StatusBar(state: SleAppState) {
    val session = state.sessionState
    val colors = LocalSleColors.current
    val connected = session.connectedReader
    val statusText = when {
        !state.platform.supportsReaderHardware -> "BIN Viewer"
        connected != null -> "${state.tr("status.reader")}: ${connected.name}"
        else -> state.tr("status.reader_none")
    }
    val statusColor = if (connected != null) {
        if (state.themeMode == AppThemeMode.DARK) colors.pscOkGreen else Color(0xFF008000)
    } else {
        Color.Red
    }

    HorizontalDivider(color = colors.paneBorder)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.windowBg)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = statusText,
            color = statusColor,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(end = 8.dp),
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val clipboard = LocalClipboardManager.current
            SleButton(
                text = state.tr("btn.copy_log").takeIf { it != "btn.copy_log" } ?: "Copy log",
                onClick = {
                    val text = state.logs.joinToString("\n") { entry ->
                        val ts = state.platform.formatTimestamp(entry.timestampEpochMs)
                        "[$ts] ${entry.message.trim()}"
                    }
                    clipboard.setText(AnnotatedString(text))
                },
                enabled = state.logs.isNotEmpty(),
                padding = PaddingValues(horizontal = 12.dp, vertical = 5.dp),
            )
            SleButton(
                text = state.tr("btn.clear_log"),
                onClick = state::clearLogs,
                padding = PaddingValues(horizontal = 12.dp, vertical = 5.dp),
            )
        }
    }
}
