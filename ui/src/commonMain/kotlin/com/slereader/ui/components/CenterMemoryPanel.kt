package com.slereader.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slereader.core.storage.TagDumpFormat
import com.slereader.ui.components.card.HexMemoryGrid
import com.slereader.ui.components.card.MemorySearchBar
import com.slereader.ui.state.SleAppState
import com.slereader.ui.state.SleTab
import com.slereader.ui.theme.LocalSleColors

@Composable
internal fun CenterMemoryPanel(
    state: SleAppState,
    isCompact: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSleColors.current
    val cs = MaterialTheme.colorScheme
    val cardType = state.effectiveCardType
    val snapshot = state.sessionState.snapshot

    val memBytes = snapshot?.mainMemory?.size ?: cardType.memorySizeBytes ?: 256
    val protBytes = snapshot?.protectionMap?.rawBytes?.size ?: ((cardType.protectionBitCount ?: 32) / 8)
    val secBytes = snapshot?.securityMemory?.rawBytes?.size ?: if (cardType.is3WireFamily) 1 else 4

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(cs.surface)
            .border(1.dp, colors.paneBorder, RoundedCornerShape(12.dp)),
    ) {
        // Tab bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = if (isCompact) 12.dp else 18.dp),
            horizontalArrangement = Arrangement.spacedBy(if (isCompact) 16.dp else 24.dp),
        ) {
            CenterTabItem(
                title = "${state.trOr("tab.main_memory", "Main Memory")} ($memBytes B)",
                selected = state.activeTab == SleTab.CARD || state.activeTab == SleTab.LOG,
                onClick = { state.activeTab = SleTab.CARD },
            )
            CenterTabItem(
                title = "${state.trOr("tab.protection", "Protection")} ($protBytes B)",
                selected = state.activeTab == SleTab.PROTECTION,
                onClick = { state.activeTab = SleTab.PROTECTION },
            )
            CenterTabItem(
                title = "${state.trOr("tab.security", "Security")} ($secBytes B)",
                selected = state.activeTab == SleTab.CHIP_INFO,
                onClick = { state.activeTab = SleTab.CHIP_INFO },
            )
            CenterTabItem(
                title = state.trOr("tab.diff", "Diff"),
                selected = state.activeTab == SleTab.DIFF,
                onClick = { state.activeTab = SleTab.DIFF },
            )
        }
        HorizontalDivider(color = colors.paneBorder)

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            when (state.activeTab) {
                SleTab.CARD, SleTab.LOG -> MainMemoryContent(state = state, isCompact = isCompact)
                SleTab.PROTECTION -> ProtectionTab(state = state, isCompact = isCompact)
                SleTab.CHIP_INFO -> ChipInfoTab(state = state)
                SleTab.DIFF -> DiffTab(state = state, isCompact = isCompact)
            }
        }
    }
}

@Composable
private fun CenterTabItem(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val colors = LocalSleColors.current
    Column(
        modifier = Modifier
            .width(IntrinsicSize.Max)
            .clickable(onClick = onClick)
            .padding(top = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title,
            color = if (selected) cs.primary else cs.onSurfaceVariant,
            fontSize = 13.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.5.dp)
                .background(if (selected) cs.primary else Color.Transparent),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MainMemoryContent(
    state: SleAppState,
    isCompact: Boolean,
) {
    val colors = LocalSleColors.current
    val cs = MaterialTheme.colorScheme
    val snapshot = state.sessionState.snapshot
    val memory = state.editableMemory
    val isConnected = state.sessionState.isConnected
    val isBusy = state.sessionState.isBusy
    var editingByteIndex by remember { mutableStateOf<Int?>(null) }
    var importMenuExpanded by remember { mutableStateOf(false) }
    var exportMenuExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Action toolbar: Address, Length, Read, Write ... Search, Import, Export
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.Bottom,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = state.trOr("label.address", "Address"),
                    color = cs.onSurfaceVariant,
                    fontSize = 11.5.sp,
                )
                ToolbarSmallInput(
                    value = state.rangeAddressInput,
                    onValueChange = state::updateRangeAddressInput,
                    enabled = !isBusy,
                    modifier = Modifier.width(74.dp),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = state.trOr("label.length", "Length"),
                    color = cs.onSurfaceVariant,
                    fontSize = 11.5.sp,
                )
                ToolbarSmallInput(
                    value = state.rangeLengthInput,
                    onValueChange = state::updateRangeLengthInput,
                    enabled = !isBusy,
                    modifier = Modifier.width(62.dp),
                )
            }

            PrimaryActionBtn(
                text = state.trOr("btn.read_short", "Read"),
                enabled = !isBusy,
                onClick = state::readRangeOrCard,
            )

            val isCardLive = isConnected && snapshot != null && snapshot.atr != null
            PrimaryActionBtn(
                text = state.trOr("btn.write_short", "Write"),
                enabled = isCardLive && !isBusy,
                onClick = state::writeRangeOrChanges,
            )

            if (!isCompact) {
                Spacer(modifier = Modifier.weight(1f))
            }

            OutlinedActionBtn(
                text = state.trOr("btn.write_from_file", "Write file"),
                enabled = isCardLive && !isBusy,
                onClick = state::requestWriteFromFile,
            )

            Box {
                OutlinedActionBtn(
                    text = "${state.trOr("btn.import", "Import")} ⌄",
                    enabled = !isBusy,
                    onClick = { importMenuExpanded = true },
                )
                DropdownMenu(
                    expanded = importMenuExpanded,
                    onDismissRequest = { importMenuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("All supported (.bin, .hex, .json, .txt)") },
                        onClick = {
                            importMenuExpanded = false
                            state.importTagDump(listOf("bin", "hex", "json", "txt"))
                        },
                    )
                    HorizontalDivider()
                    TagDumpFormat.entries.forEach { format ->
                        DropdownMenuItem(
                            text = { Text(format.label) },
                            onClick = {
                                importMenuExpanded = false
                                state.importTagDump(listOf(format.extension))
                            },
                        )
                    }
                }
            }

            Box {
                OutlinedActionBtn(
                    text = "${state.trOr("btn.export", "Export")} ⌄",
                    enabled = snapshot != null && !isBusy,
                    onClick = { exportMenuExpanded = true },
                )
                DropdownMenu(
                    expanded = exportMenuExpanded,
                    onDismissRequest = { exportMenuExpanded = false },
                ) {
                    TagDumpFormat.entries.forEach { format ->
                        DropdownMenuItem(
                            text = { Text(format.label) },
                            onClick = {
                                exportMenuExpanded = false
                                state.dumpTag(format)
                            },
                        )
                    }
                }
            }
        }

        if (snapshot != null && !snapshot.isAuthenticated && snapshot.securityMemory?.attemptsRemaining == 1) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.protectedRed.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                    .border(1.5.dp, colors.protectedRed, RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(
                    text = state.trOr(
                        "msg.last_attempt_banner",
                        "WARNING: Only 1 PIN attempt remains! An incorrect PIN will permanently lock the card.",
                    ),
                    color = colors.protectedRed,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.5.sp,
                )
            }
        }

        if (snapshot != null && memory != null) {
            MemorySearchBar(
                state = state,
                isCompact = isCompact,
                isGridEditable = !isBusy,
                isBusy = isBusy,
                onDismissInlineEdit = { editingByteIndex = null },
            )
        }

        // Hex + ASCII Grid
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (snapshot != null && memory != null) {
                HexMemoryGrid(
                    state = state,
                    snapshot = snapshot,
                    memory = memory,
                    isCompact = isCompact,
                    isGridEditable = !isBusy,
                    editingByteIndex = editingByteIndex,
                    onEditingByteChange = { editingByteIndex = it },
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colors.inputBg, RoundedCornerShape(8.dp))
                        .border(1.dp, colors.paneBorder, RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = state.trOr("msg.no_card_loaded", "No card loaded."),
                        color = cs.onSurfaceVariant,
                        fontSize = 13.5.sp,
                    )
                }
            }
        }

        // Bottom Legend
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            LegendChip(
                color = colors.paneBorder.copy(alpha = 0.85f),
                label = state.trOr("legend.protectable_writable", "Gray: protectable (writable)"),
            )
            LegendChip(
                color = colors.protectedRed.copy(alpha = 0.28f),
                label = state.trOr("legend.locked_otp", "Red: locked (OTP)"),
            )
            LegendChip(
                color = colors.selectedCellBg,
                label = state.trOr("legend.selection", "Light blue: selection"),
            )
            LegendChip(
                color = colors.changedCellBg,
                label = state.trOr("legend.modified", "Green: modified"),
            )
        }
    }
}

@Composable
private fun ToolbarSmallInput(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSleColors.current
    Box(
        modifier = modifier
            .height(36.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.inputBg)
            .border(1.dp, colors.buttonBorder, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = true,
            textStyle = TextStyle(
                color = colors.textPrimary,
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
            ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun PrimaryActionBtn(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .height(36.dp)
            .alpha(if (enabled) 1f else 0.55f)
            .clip(RoundedCornerShape(8.dp))
            .background(cs.primary)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = cs.onPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun OutlinedActionBtn(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalSleColors.current
    Box(
        modifier = Modifier
            .height(36.dp)
            .alpha(if (enabled) 1f else 0.55f)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.buttonBg)
            .border(1.dp, colors.buttonBorder, RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = colors.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun LegendChip(
    color: Color,
    label: String,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(color),
        )
        Text(
            text = label,
            color = cs.onSurfaceVariant,
            fontSize = 11.5.sp,
        )
    }
}
