package com.slereader.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slereader.core.protocol.toHexByte
import com.slereader.core.storage.TagDiffRow
import com.slereader.ui.platform.AppThemeMode
import com.slereader.ui.state.SleAppState
import com.slereader.ui.theme.LocalSleColors

@Composable
internal fun DiffTab(
    state: SleAppState,
    isCompact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSleColors.current
    val cs = MaterialTheme.colorScheme
    val isDark = state.themeMode == AppThemeMode.DARK
    val diff = state.diffResult

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // File A & File B selector cards
        if (isCompact) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DiffSlotCard(
                    slotLabel = state.trOr("label.diff_file_a", "File A"),
                    fileName = state.diffLeftName,
                    cardTypeName = state.diffLeftSnapshot?.cardType?.displayName,
                    byteCount = state.diffLeftSnapshot?.mainMemory?.size,
                    canUseCurrent = state.sessionState.snapshot != null,
                    onLoadFile = { state.loadDiffFile(0) },
                    onUseCurrent = { state.useCurrentMemoryAsDiff(0) },
                    onClear = { state.clearDiffSlot(0) },
                    modifier = Modifier.fillMaxWidth(),
                )
                DiffSlotCard(
                    slotLabel = state.trOr("label.diff_file_b", "File B"),
                    fileName = state.diffRightName,
                    cardTypeName = state.diffRightSnapshot?.cardType?.displayName,
                    byteCount = state.diffRightSnapshot?.mainMemory?.size,
                    canUseCurrent = state.sessionState.snapshot != null,
                    onLoadFile = { state.loadDiffFile(1) },
                    onUseCurrent = { state.useCurrentMemoryAsDiff(1) },
                    onClear = { state.clearDiffSlot(1) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                DiffSlotCard(
                    slotLabel = state.trOr("label.diff_file_a", "File A"),
                    fileName = state.diffLeftName,
                    cardTypeName = state.diffLeftSnapshot?.cardType?.displayName,
                    byteCount = state.diffLeftSnapshot?.mainMemory?.size,
                    canUseCurrent = state.sessionState.snapshot != null,
                    onLoadFile = { state.loadDiffFile(0) },
                    onUseCurrent = { state.useCurrentMemoryAsDiff(0) },
                    onClear = { state.clearDiffSlot(0) },
                    modifier = Modifier.weight(1f),
                )
                DiffSlotCard(
                    slotLabel = state.trOr("label.diff_file_b", "File B"),
                    fileName = state.diffRightName,
                    cardTypeName = state.diffRightSnapshot?.cardType?.displayName,
                    byteCount = state.diffRightSnapshot?.mainMemory?.size,
                    canUseCurrent = state.sessionState.snapshot != null,
                    onLoadFile = { state.loadDiffFile(1) },
                    onUseCurrent = { state.useCurrentMemoryAsDiff(1) },
                    onClear = { state.clearDiffSlot(1) },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (diff == null) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(colors.inputBg, RoundedCornerShape(8.dp))
                    .border(1.dp, colors.paneBorder, RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = state.trOr(
                        "msg.diff_load_two_files",
                        "Load two files (.bin, .hex, .json, .txt) or use the current card to compare byte-by-byte.",
                    ),
                    color = cs.onSurfaceVariant,
                    fontSize = 13.sp,
                )
            }
            return@Column
        }

        // Summary & Filter bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DiffBadge(
                text = "${state.trOr("label.diff_changed", "Changed")}: ${diff.changedCount} B",
                bg = if (diff.changedCount > 0) {
                    if (isDark) Color(0xFF7F1D1D) else Color(0xFFFEE2E2)
                } else {
                    colors.buttonBg
                },
                fg = if (diff.changedCount > 0) {
                    if (isDark) Color(0xFFFECACA) else Color(0xFFB91C1C)
                } else {
                    cs.onSurfaceVariant
                },
            )
            DiffBadge(
                text = "${state.trOr("label.diff_identical", "Identical")}: ${diff.identicalCount} B",
                bg = if (isDark) Color(0xFF14532D) else Color(0xFFDCFCE7),
                fg = if (isDark) Color(0xFFBBF7D0) else Color(0xFF15803D),
            )
            if (diff.hasSizeMismatch && !isCompact) {
                DiffBadge(
                    text = "${diff.leftSize} B vs ${diff.rightSize} B",
                    bg = if (isDark) Color(0xFF78350F) else Color(0xFFFEF3C7),
                    fg = if (isDark) Color(0xFFFDE68A) else Color(0xFFB45309),
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            val onlyDiffActive = state.diffShowOnlyChanged
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (onlyDiffActive) cs.primary else colors.buttonBg)
                    .border(
                        1.dp,
                        if (onlyDiffActive) cs.primary else colors.buttonBorder,
                        RoundedCornerShape(8.dp),
                    )
                    .clickable { state.toggleDiffOnlyChanged() }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = state.trOr("btn.only_differences", "Only differences"),
                    color = if (onlyDiffActive) cs.onPrimary else colors.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        // Diff rows
        val displayedRows = if (state.diffShowOnlyChanged) {
            diff.rows.filter { it.hasChanges }
        } else {
            diff.rows
        }

        val hScroll = rememberScrollState()
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(colors.inputBg, RoundedCornerShape(8.dp))
                .border(1.dp, colors.paneBorder, RoundedCornerShape(8.dp)),
        ) {
            if (displayedRows.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = state.trOr("msg.diff_identical_files", "Files are 100% identical."),
                        color = colors.pscOkGreen,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .horizontalScroll(hScroll)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(displayedRows, key = { it.offset }) { row ->
                        DiffRowView(row = row, isDark = isDark)
                    }
                }
            }
        }
    }
}

@Composable
private fun DiffSlotCard(
    slotLabel: String,
    fileName: String?,
    cardTypeName: String?,
    byteCount: Int?,
    canUseCurrent: Boolean,
    onLoadFile: () -> Unit,
    onUseCurrent: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSleColors.current
    val cs = MaterialTheme.colorScheme

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(colors.tabInactiveBg)
            .border(1.dp, colors.paneBorder, RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = slotLabel,
                color = colors.textPrimary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
            if (cardTypeName != null && byteCount != null) {
                Text(
                    text = "$cardTypeName · $byteCount B",
                    color = cs.onSurfaceVariant,
                    fontSize = 11.sp,
                )
            }
        }

        Text(
            text = fileName ?: "—",
            color = if (fileName != null) colors.textPrimary else cs.onSurfaceVariant,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .height(28.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(cs.primary)
                    .clickable(onClick = onLoadFile)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Load",
                    color = cs.onPrimary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                )
            }

            Box(
                modifier = Modifier
                    .height(28.dp)
                    .alpha(if (canUseCurrent) 1f else 0.5f)
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.buttonBg)
                    .border(1.dp, colors.buttonBorder, RoundedCornerShape(6.dp))
                    .clickable(enabled = canUseCurrent, onClick = onUseCurrent)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Current",
                    color = colors.textPrimary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                )
            }

            if (fileName != null) {
                Text(
                    text = "×",
                    color = cs.onSurfaceVariant,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clickable(onClick = onClear)
                        .padding(horizontal = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun DiffBadge(
    text: String,
    bg: Color,
    fg: Color,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun DiffRowView(
    row: TagDiffRow,
    isDark: Boolean,
) {
    val colors = LocalSleColors.current
    val cs = MaterialTheme.colorScheme
    val offsetHex = row.offset.toString(16).uppercase().padStart(4, '0')
    val leftBg = if (isDark) Color(0xFF7F1D1D) else Color(0xFFFEE2E2)
    val leftFg = if (isDark) Color(0xFFFECACA) else Color(0xFFB91C1C)
    val rightBg = if (isDark) Color(0xFF14532D) else Color(0xFFDCFCE7)
    val rightFg = if (isDark) Color(0xFFBBF7D0) else Color(0xFF15803D)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(if (row.hasChanges) cs.surfaceVariant.copy(alpha = 0.45f) else Color.Transparent)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        DiffLine(
            tag = "A",
            offsetHex = offsetHex,
            bytes = row.leftBytes,
            changedCols = row.changedCols,
            highlightBg = leftBg,
            highlightFg = leftFg,
            defaultFg = if (row.hasChanges) colors.textPrimary else cs.onSurfaceVariant,
        )
        DiffLine(
            tag = "B",
            offsetHex = "    ",
            bytes = row.rightBytes,
            changedCols = row.changedCols,
            highlightBg = rightBg,
            highlightFg = rightFg,
            defaultFg = if (row.hasChanges) colors.textPrimary else cs.onSurfaceVariant,
        )
        HorizontalDivider(color = colors.paneBorder.copy(alpha = 0.5f), modifier = Modifier.padding(top = 3.dp))
    }
}

@Composable
private fun DiffLine(
    tag: String,
    offsetHex: String,
    bytes: ByteArray?,
    changedCols: Set<Int>,
    highlightBg: Color,
    highlightFg: Color,
    defaultFg: Color,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = offsetHex,
            color = cs.onSurfaceVariant,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.5.sp,
            modifier = Modifier.width(38.dp),
        )
        Text(
            text = tag,
            color = cs.onSurfaceVariant,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            modifier = Modifier.width(14.dp),
        )
        for (col in 0 until 16) {
            val b = if (bytes != null && col < bytes.size) bytes[col] else null
            val hex = if (b != null) (b.toInt() and 0xFF).toHexByte() else "--"
            val changed = col in changedCols
            Box(
                modifier = Modifier
                    .width(23.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (changed) highlightBg else Color.Transparent)
                    .padding(vertical = 1.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = hex,
                    color = if (changed) highlightFg else defaultFg,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.5.sp,
                    fontWeight = if (changed) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        val ascii = buildString(16) {
            for (col in 0 until 16) {
                val b = if (bytes != null && col < bytes.size) bytes[col] else null
                if (b == null) {
                    append(' ')
                } else {
                    val v = b.toInt() and 0xFF
                    append(if (v in 32..126) v.toChar() else '.')
                }
            }
        }
        Text(
            text = ascii,
            color = defaultFg,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.5.sp,
        )
    }
}
