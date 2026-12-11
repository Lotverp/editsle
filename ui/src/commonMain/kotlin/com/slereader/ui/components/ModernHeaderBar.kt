package com.slereader.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slereader.core.model.CardType
import com.slereader.core.storage.I18nCatalog
import com.slereader.ui.platform.AppThemeMode
import com.slereader.ui.state.SleAppState
import com.slereader.ui.theme.LocalSleColors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private const val HEADER_REPO_URL = "https://github.com/Lotverp/editsle"
private const val HEADER_SPONSOR_URL = "https://buymeacoffee.com/lotverp"

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ModernHeaderBar(
    state: SleAppState,
    isCompact: Boolean,
    appIcon: Painter? = null,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSleColors.current
    val cs = MaterialTheme.colorScheme
    var readerExpanded by remember { mutableStateOf(false) }
    var chipExpanded by remember { mutableStateOf(false) }
    var langExpanded by remember { mutableStateOf(false) }
    var settingsExpanded by remember { mutableStateOf(false) }

    val readers = state.sessionState.readers
    val rawReaderName = state.sessionState.connectedReader?.name ?: state.selectedReader?.name
    val currentReaderName = rawReaderName?.let(::formatReaderDisplayName)
        ?: state.trOr("msg.no_readers", "No readers")

    val isConnected = state.sessionState.isConnected
    val hasSnapshot = state.sessionState.snapshot != null
    val isDark = state.themeMode == AppThemeMode.DARK

    val (pillBg, pillDot, pillTextColor, pillLabel) = when {
        isConnected && hasSnapshot -> Quad(
            if (isDark) Color(0xFF14532D) else Color(0xFFDCFCE7),
            Color(0xFF22C55E),
            if (isDark) Color(0xFFBBF7D0) else Color(0xFF15803D),
            state.trOr("status.card_inserted", "Card inserted"),
        )
        isConnected -> Quad(
            if (isDark) Color(0xFF78350F) else Color(0xFFFEF3C7),
            Color(0xFFF59E0B),
            if (isDark) Color(0xFFFDE68A) else Color(0xFFB45309),
            state.trOr("status.reader_connected", "Reader connected"),
        )
        else -> Quad(
            if (isDark) Color(0xFF334155) else Color(0xFFF1F5F9),
            Color(0xFF94A3B8),
            if (isDark) Color(0xFFCBD5E1) else Color(0xFF475569),
            state.trOr("status.disconnected", "Disconnected"),
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(cs.surface)
            .padding(horizontal = if (isCompact) 12.dp else 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            // Left: Chip Icon + Title (click for UI scale settings)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { settingsExpanded = true }
                    .padding(vertical = 2.dp, horizontal = 4.dp),
            ) {
                if (appIcon != null) {
                    Image(
                        painter = appIcon,
                        contentDescription = "editsle",
                        modifier = Modifier.size(28.dp).clip(RoundedCornerShape(6.dp)),
                    )
                } else {
                    SmartCardChipIcon(modifier = Modifier.size(26.dp), tint = cs.primary)
                }
                Text(
                    text = state.trOr("app.title", "Editsle"),
                    color = colors.textPrimary,
                    fontSize = if (isCompact) 16.sp else 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                DropdownMenu(expanded = settingsExpanded, onDismissRequest = { settingsExpanded = false }) {
                    val uiScaleLabel = state.trOr("label.ui_scale", "UI Scale")
                    listOf(1.0f to "100%", 1.15f to "115%", 1.30f to "130%").forEach { (scaleVal, label) ->
                        val selected = abs(state.uiScale - scaleVal) < 0.01f
                        DropdownMenuItem(
                            text = { Text(if (selected) "[x] $uiScaleLabel: $label" else "[ ] $uiScaleLabel: $label") },
                            onClick = {
                                settingsExpanded = false
                                state.updateUiScale(scaleVal)
                            },
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = {
                            Text(
                                "${state.trOr("btn.check_updates", "Check for updates")} (v${state.platform.currentAppVersion})",
                            )
                        },
                        onClick = {
                            settingsExpanded = false
                            state.checkForUpdates(manual = true)
                        },
                    )
                }
            }

            if (!isCompact) {
                Spacer(modifier = Modifier.weight(1f))

                ReaderAndChipSelectors(
                    state = state,
                    currentReaderName = currentReaderName,
                    readerExpanded = readerExpanded,
                    onReaderExpandedChange = { readerExpanded = it },
                    chipExpanded = chipExpanded,
                    onChipExpandedChange = { chipExpanded = it },
                )
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            // Status pill
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(pillBg)
                    .clickable {
                        when {
                            isConnected -> state.disconnectReader()
                            readers.isEmpty() -> state.refreshReaders(interactive = true)
                            else -> state.selectAndConnectReader(state.selectedReader ?: readers.first())
                        }
                    }
                    .padding(horizontal = 11.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(pillDot),
                )
                Text(
                    text = pillLabel,
                    color = pillTextColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }

            // Language selector
            Box {
                HeaderDropdownButton(
                    text = state.currentLanguage.uppercase(),
                    onClick = { langExpanded = true },
                    modifier = Modifier.widthIn(min = 56.dp, max = 72.dp),
                )
                DropdownMenu(expanded = langExpanded, onDismissRequest = { langExpanded = false }) {
                    state.availableLanguages.forEach { code ->
                        val selected = code == state.currentLanguage
                        val label = I18nCatalog.displayName(code)
                        DropdownMenuItem(
                            text = { Text(if (selected) "[x] $label ($code)" else "[ ] $label ($code)", fontSize = 13.sp) },
                            onClick = {
                                langExpanded = false
                                state.setLanguage(code)
                            },
                        )
                    }
                }
            }

            // Sun / Moon theme toggle button
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.buttonBg)
                    .border(1.dp, colors.buttonBorder, RoundedCornerShape(8.dp))
                    .clickable {
                        state.setTheme(if (isDark) AppThemeMode.LIGHT else AppThemeMode.DARK)
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (isDark) {
                    SunIcon(tint = Color(0xFFFBBF24), modifier = Modifier.size(18.dp))
                } else {
                    MoonIcon(tint = colors.textPrimary, modifier = Modifier.size(17.dp))
                }
            }

            if (!isCompact) {
                state.availableUpdate?.let { upd ->
                    UpdateBadgePill(
                        version = upd.latestVersion,
                        onClick = state::openUpdateDialog,
                    )
                }
                BuyMeACoffeeButton(state = state)
            }

            // GitHub button
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.buttonBg)
                    .border(1.dp, colors.buttonBorder, RoundedCornerShape(8.dp))
                    .clickable { state.openUrl(HEADER_REPO_URL) },
                contentAlignment = Alignment.Center,
            ) {
                HeaderGitHubIcon(tint = colors.textPrimary, modifier = Modifier.size(18.dp))
            }
        }

        if (isCompact) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                ReaderAndChipSelectors(
                    state = state,
                    currentReaderName = currentReaderName,
                    readerExpanded = readerExpanded,
                    onReaderExpandedChange = { readerExpanded = it },
                    chipExpanded = chipExpanded,
                    onChipExpandedChange = { chipExpanded = it },
                )
                state.availableUpdate?.let { upd ->
                    UpdateBadgePill(
                        version = upd.latestVersion,
                        onClick = state::openUpdateDialog,
                    )
                }
                BuyMeACoffeeButton(state = state)
            }
        }
    }
}

@Composable
private fun UpdateBadgePill(
    version: String,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(cs.primary)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "↑ v$version",
            color = cs.onPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReaderAndChipSelectors(
    state: SleAppState,
    currentReaderName: String,
    readerExpanded: Boolean,
    onReaderExpandedChange: (Boolean) -> Unit,
    chipExpanded: Boolean,
    onChipExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val readers = state.sessionState.readers
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = state.tr("label.reader"),
            color = cs.onSurfaceVariant,
            fontSize = 12.5.sp,
        )
        Box {
            HeaderDropdownButton(
                text = currentReaderName,
                onClick = { onReaderExpandedChange(true) },
                modifier = Modifier.widthIn(min = 130.dp, max = 210.dp),
            )
            DropdownMenu(expanded = readerExpanded, onDismissRequest = { onReaderExpandedChange(false) }) {
                readers.forEach { dev ->
                    DropdownMenuItem(
                        text = { Text(formatReaderDisplayName(dev.name), fontSize = 13.sp) },
                        onClick = {
                            onReaderExpandedChange(false)
                            state.selectAndConnectReader(dev)
                        },
                    )
                }
                if (readers.isNotEmpty()) {
                    HorizontalDivider()
                }
                DropdownMenuItem(
                    text = { Text(state.trOr("btn.refresh_readers", "Refresh readers"), fontSize = 13.sp) },
                    onClick = {
                        onReaderExpandedChange(false)
                        state.refreshReaders(interactive = true)
                    },
                )
            }
        }

        Text(
            text = state.trOr("label.chip", "Chip"),
            color = cs.onSurfaceVariant,
            fontSize = 12.5.sp,
        )
        Box {
            HeaderDropdownButton(
                text = state.detectedOrOverrideChipType?.displayName ?: "—",
                onClick = { onChipExpandedChange(true) },
                modifier = Modifier.widthIn(min = 84.dp, max = 120.dp),
            )
            DropdownMenu(expanded = chipExpanded, onDismissRequest = { onChipExpandedChange(false) }) {
                DropdownMenuItem(
                    text = { Text("Auto", fontSize = 13.sp) },
                    onClick = {
                        onChipExpandedChange(false)
                        state.setChipOverride(null)
                    },
                )
                HorizontalDivider()
                listOf(CardType.SLE4442, CardType.SLE5542, CardType.SLE4428, CardType.SLE5528).forEach { chip ->
                    DropdownMenuItem(
                        text = { Text(chip.displayName, fontSize = 13.sp) },
                        onClick = {
                            onChipExpandedChange(false)
                            state.setChipOverride(chip)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun BuyMeACoffeeButton(state: SleAppState) {
    Box(
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFFFFDD00))
            .border(1.dp, Color(0xFFD4B200), RoundedCornerShape(8.dp))
            .clickable { state.openUrl(HEADER_SPONSOR_URL) }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = state.trOr("msg.buy_me_coffee", "Buy me a coffee"),
            color = Color(0xFF1A1A1A),
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

@Composable
private fun HeaderDropdownButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSleColors.current
    Row(
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.inputBg)
            .border(1.dp, colors.buttonBorder, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = text,
            color = colors.textPrimary,
            fontSize = 12.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = "⌄",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp,
        )
    }
}

@Composable
private fun MoonIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val path = remember {
        PathParser().parsePathString(
            "M21 12.79A9 9 0 1 1 11.21 3 7 7 0 0 0 21 12.79Z",
        ).toPath()
    }
    Canvas(modifier = modifier) {
        val scaled = Path().apply {
            addPath(path)
            transform(Matrix().apply { scale(x = size.width / 24f, y = size.height / 24f) })
        }
        drawPath(path = scaled, color = tint, style = Stroke(width = size.width * 0.085f))
    }
}

@Composable
private fun SunIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val r = size.width * 0.22f
        drawCircle(color = tint, radius = r, center = Offset(cx, cy), style = Stroke(width = size.width * 0.09f))
        val rayInner = size.width * 0.34f
        val rayOuter = size.width * 0.46f
        for (i in 0 until 8) {
            val angle = i * (PI / 4.0)
            val cosA = cos(angle).toFloat()
            val sinA = sin(angle).toFloat()
            drawLine(
                color = tint,
                start = Offset(cx + rayInner * cosA, cy + rayInner * sinA),
                end = Offset(cx + rayOuter * cosA, cy + rayOuter * sinA),
                strokeWidth = size.width * 0.085f,
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
private fun HeaderGitHubIcon(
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
private fun SmartCardChipIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        drawRoundRect(
            color = tint.copy(alpha = 0.14f),
            topLeft = Offset(w * 0.06f, h * 0.16f),
            size = Size(w * 0.88f, h * 0.68f),
            cornerRadius = CornerRadius(w * 0.14f, w * 0.14f),
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.06f, h * 0.16f),
            size = Size(w * 0.88f, h * 0.68f),
            cornerRadius = CornerRadius(w * 0.14f, w * 0.14f),
            style = Stroke(width = w * 0.08f),
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.22f, h * 0.34f),
            size = Size(w * 0.26f, h * 0.28f),
            cornerRadius = CornerRadius(w * 0.05f, w * 0.05f),
            style = Stroke(width = w * 0.07f),
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.60f, h * 0.42f),
            end = Offset(w * 0.78f, h * 0.42f),
            strokeWidth = w * 0.07f,
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.60f, h * 0.56f),
            end = Offset(w * 0.72f, h * 0.56f),
            strokeWidth = w * 0.07f,
        )
    }
}

private fun formatReaderDisplayName(raw: String): String {
    var s = raw.trim()
    s = s.replace(Regex("""\s+\d{2}\s+\d{2}$"""), "")
    s = s.replace(Regex("""\s*\[[^\]]*]$"""), "")
    s = s.replace(Regex("""\s*\(\d+\)$"""), "")
    s = s.replace(Regex("""\s+(?:ICC|Smart\s*Card|USB|Contact)\s+Reader$""", RegexOption.IGNORE_CASE), "")
    s = s.replace(Regex("""^ACS\s+""", RegexOption.IGNORE_CASE), "")
    return s.trim().ifEmpty { raw }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
