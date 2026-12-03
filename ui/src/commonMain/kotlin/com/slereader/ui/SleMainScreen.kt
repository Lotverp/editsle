package com.slereader.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.slereader.ui.components.ChipInfoTab
import com.slereader.ui.components.LogPanel
import com.slereader.ui.components.MainTabBar
import com.slereader.ui.components.ProtectionTab
import com.slereader.ui.components.ReaderToolbar
import com.slereader.ui.components.SleAppDialogs
import com.slereader.ui.components.StatusBar
import com.slereader.ui.components.TopMenuBar
import com.slereader.ui.components.card.CardTab
import com.slereader.ui.state.SleAppState
import com.slereader.ui.state.SleTab
import com.slereader.ui.theme.LocalSleColors
import com.slereader.ui.theme.SleTheme

@Composable
fun SleMainScreen(
    state: SleAppState,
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
                    val isCompact = maxWidth < 780.dp
                    val useTabbedLog = isCompact || maxHeight < 640.dp
                    LaunchedEffect(useTabbedLog) {
                        if (!useTabbedLog && state.activeTab == SleTab.LOG) {
                            state.activeTab = SleTab.CARD
                        }
                    }

                    Column(modifier = Modifier.fillMaxSize()) {
                        TopMenuBar(
                            state = state,
                            uiScale = uiScale,
                            onUiScaleChange = state::updateUiScale,
                            onExitRequested = onExitRequested,
                        )
                        HorizontalDivider(color = colors.paneBorder)

                        if (state.platform.supportsReaderHardware) {
                            ReaderToolbar(state = state, isCompact = isCompact)
                        }

                        if (useTabbedLog) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                            ) {
                                MainTabBar(state = state, isCompact = isCompact, includeLogTab = true)
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .border(1.dp, colors.paneBorder),
                                ) {
                                    when (state.activeTab) {
                                        SleTab.CARD -> CardTab(state = state, isCompact = isCompact)
                                        SleTab.CHIP_INFO -> ChipInfoTab(state = state)
                                        SleTab.PROTECTION -> ProtectionTab(state = state, isCompact = isCompact)
                                        SleTab.LOG -> LogPanel(state = state, softWrap = true)
                                    }
                                }
                            }
                        } else {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Column(modifier = Modifier.weight(0.76f).fillMaxWidth()) {
                                    MainTabBar(state = state, isCompact = false, includeLogTab = false)
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .border(1.dp, colors.paneBorder),
                                    ) {
                                        when (state.activeTab) {
                                            SleTab.CARD, SleTab.LOG -> CardTab(state = state, isCompact = false)
                                            SleTab.CHIP_INFO -> ChipInfoTab(state = state)
                                            SleTab.PROTECTION -> ProtectionTab(state = state, isCompact = false)
                                        }
                                    }
                                }

                                LogPanel(
                                    state = state,
                                    modifier = Modifier.weight(0.24f),
                                )
                            }
                        }

                        StatusBar(state = state)
                    }
                }
            }

            SleAppDialogs(state = state)
        }
    }
}
