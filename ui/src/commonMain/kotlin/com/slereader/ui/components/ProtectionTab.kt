package com.slereader.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slereader.core.protocol.toHexByte
import com.slereader.ui.state.SleAppState
import com.slereader.ui.theme.LocalSleColors

@Composable
fun ProtectionTab(
    state: SleAppState,
    isCompact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val snapshot = state.sessionState.snapshot
    val pm = snapshot?.protectionMap
    val colors = LocalSleColors.current

    Column(
        modifier = modifier.fillMaxSize().padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val infoText = when {
                snapshot == null -> ""
                pm == null -> state.tr("msg.no_protection_memory")
                pm.size == 0 -> state.tr("msg.no_protection_bits")
                else -> "${state.tr("label.protection_bits")}: ${pm.size}"
            }
            Text(
                text = infoText,
                color = colors.textPrimary,
                fontSize = if (isCompact) 14.sp else 15.sp,
                modifier = Modifier.weight(1f),
            )
            SleButton(
                text = state.tr("btn.reload"),
                onClick = state::reloadProtectionMap,
                enabled = state.sessionState.isConnected && !state.sessionState.isBusy,
            )
            SleButton(
                text = state.tr("btn.write_protection"),
                onClick = state::requestProtectBits,
                enabled = pm != null && pm.size > 0 && state.sessionState.isConnected && !state.sessionState.isBusy,
            )
        }

        if (pm == null || pm.size == 0) {
            Box(modifier = Modifier.fillMaxSize())
            return@Column
        }

        val hScroll = rememberScrollState()

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.protectionGridBg)
                .border(1.dp, colors.paneBorder),
        ) {
            val cols = when {
                isCompact || maxWidth < 560.dp -> 4
                maxWidth < 940.dp -> 8
                else -> 16
            }
            val rowCount = (pm.size + cols - 1) / cols
            val rowIndices = remember(rowCount) { (0 until rowCount).toList() }
            val offsetWidth = when {
                cols == 4 -> 50.dp
                cols == 8 -> 54.dp
                else -> 62.dp
            }
            val gridOverhead = if (cols == 4) 32.dp else if (cols == 8) 48.dp else 80.dp
            val rawCellWidth = (maxWidth - offsetWidth - gridOverhead) / cols
            val cellWidth = when (cols) {
                4 -> rawCellWidth.coerceIn(68.dp, 108.dp)
                8 -> rawCellWidth.coerceIn(58.dp, 84.dp)
                else -> rawCellWidth.coerceIn(50.dp, 64.dp)
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .horizontalScroll(hScroll)
                    .padding(4.dp),
            ) {
                // Column headers
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(bottom = 4.dp),
                ) {
                    Spacer(Modifier.width(offsetWidth))
                    for (c in 0 until cols) {
                        Text(
                            text = c.toHexByte(),
                            color = colors.protectionLabelFg,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .width(cellWidth)
                                .border(1.dp, colors.protectionCellBorder)
                                .padding(3.dp),
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(rowIndices, key = { it }) { rowIdx ->
                        val base = rowIdx * cols
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = base.toString(16).uppercase().padStart(4, '0'),
                                color = colors.protectionLabelFg,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                textAlign = TextAlign.End,
                                modifier = Modifier
                                    .width(offsetWidth)
                                    .border(1.dp, colors.protectionCellBorder)
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                            )

                            for (col in 0 until cols) {
                                val bitIdx = base + col
                                if (bitIdx >= pm.size) break
                                val origProtected = pm.isProtected(bitIdx)
                                val pending = bitIdx in state.pendingProtectIndices
                                val checked = origProtected || pending
                                val fgColor = when {
                                    origProtected -> colors.protectedRed
                                    pending -> colors.pendingAmber
                                    else -> colors.writableGreen
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    modifier = Modifier
                                        .width(cellWidth)
                                        .height(if (isCompact) 36.dp else 30.dp)
                                        .border(1.dp, colors.protectionCellBorder)
                                        .clickable(
                                            enabled = !origProtected &&
                                                state.sessionState.isConnected &&
                                                !state.sessionState.isBusy,
                                        ) {
                                            state.togglePendingProtection(bitIdx)
                                        }
                                        .padding(horizontal = 6.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(16.dp)
                                            .background(
                                                if (checked) fgColor.copy(alpha = 0.25f) else Color.Transparent,
                                                RoundedCornerShape(2.dp),
                                            )
                                            .border(1.dp, fgColor, RoundedCornerShape(2.dp)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (checked) {
                                            Text(
                                                text = "x",
                                                color = fgColor,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                    }
                                    Text(
                                        text = (bitIdx and 0xFF).toHexByte(),
                                        color = fgColor,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
