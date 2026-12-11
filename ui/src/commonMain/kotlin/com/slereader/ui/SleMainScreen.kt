package com.slereader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slereader.ui.components.CenterMemoryPanel
import com.slereader.ui.components.ModernHeaderBar
import com.slereader.ui.components.ModernLogCard
import com.slereader.ui.components.PscAuthAndLogColumn
import com.slereader.ui.components.PscAuthCard
import com.slereader.ui.components.SavedPinsPanel
import com.slereader.ui.components.SleAppDialogs
import com.slereader.ui.state.SleAppState
import com.slereader.ui.theme.LocalSleColors
import com.slereader.ui.theme.SleTheme

private enum class CompactSection {
    MEMORY,
    PSC_AND_PINS,
    LOG,
}

@Composable
fun SleMainScreen(
    state: SleAppState,
    appIcon: Painter? = null,
    onExitRequested: (() -> Unit)? = null,
) {
    val uiScale = state.uiScale
    val baseDensity = LocalDensity.current
    val scaledDensity = remember(baseDensity, uiScale) {
        Density(density = baseDensity.density * uiScale, fontScale = baseDensity.fontScale)
    }

    CompositionLocalProvider(LocalDensity provides scaledDensity) {
        SleTheme(themeMode = state.themeMode) {
            val colors = LocalSleColors.current
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .onPreviewKeyEvent { event ->
                        val mod = event.isCtrlPressed || event.isMetaPressed
                        when {
                            event.type == KeyEventType.KeyDown && mod && event.key == Key.Spacebar -> {
                                state.clearLogs()
                                true
                            }
                            event.type == KeyEventType.KeyDown && mod && event.key == Key.F -> {
                                state.requestSearchFocus()
                                true
                            }
                            event.type == KeyEventType.KeyDown && mod && event.key == Key.Zero -> {
                                state.updateUiScale(1.0f)
                                true
                            }
                            else -> false
                        }
                    }
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (event.type == PointerEventType.Scroll &&
                                    (event.keyboardModifiers.isCtrlPressed || event.keyboardModifiers.isMetaPressed)
                                ) {
                                    val deltaY = event.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                                    if (deltaY != 0f) {
                                        val step = if (deltaY < 0f) 0.05f else -0.05f
                                        state.updateUiScale(state.uiScale + step)
                                        event.changes.forEach { it.consume() }
                                    }
                                }
                            }
                        }
                    },
                color = colors.windowBg,
            ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing),
                ) {
                    val isCompact = maxWidth < 860.dp

                    Column(modifier = Modifier.fillMaxSize()) {
                        ModernHeaderBar(state = state, isCompact = isCompact, appIcon = appIcon)
                        HorizontalDivider(color = colors.paneBorder)

                        if (isCompact) {
                            var compactSection by remember { mutableStateOf(CompactSection.MEMORY) }
                            val cs = MaterialTheme.colorScheme

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(10.dp),
                            ) {
                                when (compactSection) {
                                    CompactSection.MEMORY -> CenterMemoryPanel(
                                        state = state,
                                        isCompact = true,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    CompactSection.PSC_AND_PINS -> Column(
                                        modifier = Modifier.fillMaxSize(),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        PscAuthCard(state = state)
                                        SavedPinsPanel(
                                            state = state,
                                            modifier = Modifier.weight(1f).fillMaxWidth(),
                                        )
                                    }
                                    CompactSection.LOG -> ModernLogCard(
                                        state = state,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }

                            HorizontalDivider(color = colors.paneBorder)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(cs.surface)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CompactNavPill(
                                    label = state.trOr("tab.main_memory", "Memory"),
                                    selected = compactSection == CompactSection.MEMORY,
                                    onClick = { compactSection = CompactSection.MEMORY },
                                    modifier = Modifier.weight(1f),
                                )
                                CompactNavPill(
                                    label = state.trOr("title.saved_pins", "PINs & PSC"),
                                    selected = compactSection == CompactSection.PSC_AND_PINS,
                                    onClick = { compactSection = CompactSection.PSC_AND_PINS },
                                    modifier = Modifier.weight(1f),
                                )
                                CompactNavPill(
                                    label = state.trOr("title.log", "Log"),
                                    selected = compactSection == CompactSection.LOG,
                                    onClick = { compactSection = CompactSection.LOG },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(18.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                SavedPinsPanel(
                                    state = state,
                                    modifier = Modifier.width(244.dp).fillMaxHeight(),
                                )
                                CenterMemoryPanel(
                                    state = state,
                                    isCompact = false,
                                    modifier = Modifier.weight(1f).fillMaxHeight(),
                                )
                                PscAuthAndLogColumn(
                                    state = state,
                                    modifier = Modifier.width(260.dp).fillMaxHeight(),
                                )
                            }
                        }
                    }
                }
            }

            SleAppDialogs(state = state)
        }
    }
}

@Composable
private fun CompactNavPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSleColors.current
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .height(36.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) cs.primary else colors.buttonBg)
            .border(1.dp, if (selected) cs.primary else colors.buttonBorder, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) cs.onPrimary else colors.textPrimary,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}
