package com.slereader.ui.components.card

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slereader.core.storage.TagDumpFormat
import com.slereader.ui.components.SleButton
import com.slereader.ui.components.SleCompactInput
import com.slereader.ui.state.SleAppState
import com.slereader.ui.theme.LocalSleColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CardTab(
    state: SleAppState,
    isCompact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val snapshot = state.sessionState.snapshot
    val memory = state.editableMemory
    val isConnected = state.sessionState.isConnected
    val isBusy = state.sessionState.isBusy
    val colors = LocalSleColors.current

    Column(
        modifier = modifier.fillMaxSize().padding(if (isCompact) 6.dp else 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (snapshot != null) {
            val isCardLive = isConnected && snapshot.atr != null
            val is3Byte = snapshot.cardType.pscLengthBytes != 2
            val pscLabel = if (is3Byte) state.tr("label.psc_3bytes") else state.tr("label.psc_2bytes")
            val pscPlaceholder = if (is3Byte) state.tr("placeholder.psc_3byte") else state.tr("placeholder.psc_2byte")
            val onPscChange: (String) -> Unit = { raw ->
                val filtered = raw.uppercase().filter { it in '0'..'9' || it in 'A'..'F' || it == ' ' }
                val maxLen = if (is3Byte) 12 else 8
                if (filtered.length <= maxLen) state.pscInput = filtered
            }

            if (isCompact) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (is3Byte) "${state.tr("label.psc")} (3B)" else "${state.tr("label.psc")} (2B)",
                            color = colors.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        SleCompactInput(
                            value = state.pscInput,
                            onValueChange = onPscChange,
                            placeholder = pscPlaceholder,
                            enabled = !isBusy,
                            modifier = Modifier.weight(1f),
                        )
                        SleButton(
                            text = state.tr("btn.auth_psc"),
                            onClick = state::authenticatePsc,
                            enabled = isCardLive && !isBusy,
                        )
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SleButton(
                            text = state.tr("btn.obtain_psc"),
                            onClick = state::obtainPscSafe,
                            enabled = isCardLive && !isBusy,
                        )
                        SleButton(
                            text = state.tr("btn.change_psc"),
                            onClick = state::requestChangePsc,
                            enabled = isCardLive && !isBusy,
                        )
                        SleButton(
                            text = state.tr("btn.write_changes"),
                            onClick = state::requestWriteChanges,
                            enabled = isCardLive && !isBusy,
                        )
                        DumpTagMenuButton(state = state, enabled = !isBusy)
                    }
                }
            } else {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = pscLabel,
                        color = colors.textPrimary,
                        fontSize = 15.sp,
                    )
                    SleCompactInput(
                        value = state.pscInput,
                        onValueChange = onPscChange,
                        placeholder = pscPlaceholder,
                        enabled = !isBusy,
                        modifier = Modifier.width(145.dp),
                    )
                    SleButton(
                        text = state.tr("btn.auth_psc"),
                        onClick = state::authenticatePsc,
                        enabled = isCardLive && !isBusy,
                    )
                    SleButton(
                        text = state.tr("btn.change_psc"),
                        onClick = state::requestChangePsc,
                        enabled = isCardLive && !isBusy,
                    )
                    SleButton(
                        text = state.tr("btn.write_changes"),
                        onClick = state::requestWriteChanges,
                        enabled = isCardLive && !isBusy,
                    )
                    SleButton(
                        text = state.tr("btn.obtain_psc"),
                        onClick = state::obtainPscSafe,
                        enabled = isCardLive && !isBusy,
                    )
                    DumpTagMenuButton(state = state, enabled = !isBusy)
                }
            }

            if (!snapshot.isAuthenticated && snapshot.securityMemory?.attemptsRemaining == 1) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.protectedRed.copy(alpha = 0.16f), RoundedCornerShape(4.dp))
                        .border(2.dp, colors.protectedRed, RoundedCornerShape(4.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = state.trOr(
                            "msg.last_attempt_banner",
                            "WARNING: Only 1 PIN attempt remains! An incorrect PIN will permanently lock the card. Reset the error counter with the original reader if possible.",
                        ),
                        color = colors.protectedRed,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                    )
                }
            }
        }

        if (snapshot == null || memory == null) {
            Box(modifier = Modifier.fillMaxSize())
            return@Column
        }

        val isGridEditable = isConnected && snapshot.atr != null
        var editingByteIndex by remember(memory.size, isGridEditable) { mutableStateOf<Int?>(null) }

        MemorySearchBar(
            state = state,
            isCompact = isCompact,
            isGridEditable = isGridEditable,
            isBusy = isBusy,
            onDismissInlineEdit = { editingByteIndex = null },
        )

        HexMemoryGrid(
            state = state,
            snapshot = snapshot,
            memory = memory,
            isCompact = isCompact,
            isGridEditable = isGridEditable,
            editingByteIndex = editingByteIndex,
            onEditingByteChange = { editingByteIndex = it },
        )
    }
}

@Composable
private fun DumpTagMenuButton(
    state: SleAppState,
    enabled: Boolean,
) {
    val colors = LocalSleColors.current
    var dumpMenuExpanded by remember { mutableStateOf(false) }
    Box {
        SleButton(
            text = "${state.trOr("btn.dump_tag", "Dump Tag")} ▼",
            onClick = { dumpMenuExpanded = !dumpMenuExpanded },
            enabled = enabled,
        )
        DropdownMenu(
            expanded = dumpMenuExpanded,
            onDismissRequest = { dumpMenuExpanded = false },
            containerColor = colors.buttonBg,
        ) {
            TagDumpFormat.entries.forEach { format ->
                DropdownMenuItem(
                    text = { Text(text = format.label, color = colors.textPrimary) },
                    onClick = {
                        dumpMenuExpanded = false
                        state.dumpTag(format)
                    },
                )
            }
        }
    }
}
