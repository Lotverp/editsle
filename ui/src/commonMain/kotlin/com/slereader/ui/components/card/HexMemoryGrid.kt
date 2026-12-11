package com.slereader.ui.components.card

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slereader.core.model.CardSnapshot
import com.slereader.core.protocol.toHexByte
import com.slereader.ui.components.SleButton
import com.slereader.ui.components.SleCompactInput
import com.slereader.ui.state.SleAppState
import com.slereader.ui.theme.LocalSleColors

@Composable
internal fun HexMemoryGrid(
    state: SleAppState,
    snapshot: CardSnapshot,
    memory: ByteArray,
    isCompact: Boolean,
    isGridEditable: Boolean,
    editingByteIndex: Int?,
    onEditingByteChange: (Int?) -> Unit,
) {
    val colors = LocalSleColors.current
    val hScroll = rememberScrollState()
    val listState = rememberLazyListState()
    val activeMatchRange = state.activeSearchMatchRange
    val searchMatchedIndices = state.searchMatchedIndices

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.inputBg, RoundedCornerShape(8.dp))
            .border(1.dp, colors.paneBorder, RoundedCornerShape(8.dp)),
    ) {
        val bytesPerRow = if (isCompact || maxWidth < 520.dp) 8 else 16
        val rowCount = (memory.size + bytesPerRow - 1) / bytesPerRow
        val rowIndices = remember(rowCount) { (0 until rowCount).toList() }

        LaunchedEffect(state.activeSearchMatchIndex, activeMatchRange, bytesPerRow) {
            if (activeMatchRange != null) {
                val targetRow = (activeMatchRange.first / bytesPerRow).coerceIn(0, (rowCount - 1).coerceAtLeast(0))
                val visibleRows = listState.layoutInfo.visibleItemsInfo.map { it.index }
                if (targetRow !in visibleRows) {
                    listState.animateScrollToItem(targetRow)
                }
            }
        }

        val cellBoundsMap = remember(memory.size, bytesPerRow) { mutableMapOf<Int, Rect>() }
        var gridOriginInRoot by remember { mutableStateOf(Offset.Zero) }

        fun findCellIndexAtRootPoint(rootPt: Offset): Int? {
            for ((idx, rect) in cellBoundsMap) {
                if (rect.contains(rootPt)) return idx
            }
            return null
        }

        val offsetWidth = when {
            bytesPerRow == 8 && maxWidth < 460.dp -> 44.dp
            bytesPerRow == 8 -> 50.dp
            else -> 52.dp
        }
        val asciiWidth = when {
            bytesPerRow == 8 && maxWidth < 460.dp -> 82.dp
            bytesPerRow == 8 -> 96.dp
            maxWidth < 740.dp -> 144.dp
            else -> 160.dp
        }
        val gridOverhead = if (isCompact) 24.dp else 32.dp
        val rawCellWidth = (maxWidth - offsetWidth - asciiWidth - gridOverhead) / bytesPerRow
        val cellWidth = if (bytesPerRow == 8) {
            rawCellWidth.coerceIn(28.dp, 46.dp)
        } else {
            rawCellWidth.coerceIn(24.dp, 36.dp)
        }
        val cellFontSize = if (cellWidth < 29.dp) 12.sp else 12.5.sp
        val asciiFontSize = 12.5.sp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .horizontalScroll(hScroll),
        ) {
            HexGridHeader(
                bytesPerRow = bytesPerRow,
                offsetWidth = offsetWidth,
                cellWidth = cellWidth,
                asciiWidth = asciiWidth,
            )
            HorizontalDivider(color = colors.paneBorder)

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(if (isCompact) 4.dp else 6.dp)
                    .onGloballyPositioned { coords -> gridOriginInRoot = coords.positionInRoot() }
                    .let { base ->
                        if (!isCompact) {
                            base.pointerInput(memory.size, bytesPerRow) {
                                var dragSelecting = false
                                detectDragGestures(
                                    onDragStart = { localOffset ->
                                        val startIdx = findCellIndexAtRootPoint(gridOriginInRoot + localOffset)
                                        if (startIdx != null) {
                                            dragSelecting = true
                                            onEditingByteChange(null)
                                            state.selectSingleCell(startIdx)
                                        } else {
                                            dragSelecting = false
                                        }
                                    },
                                    onDrag = { change, _ ->
                                        if (dragSelecting) {
                                            val hoverIdx = findCellIndexAtRootPoint(gridOriginInRoot + change.position)
                                            if (hoverIdx != null) {
                                                change.consume()
                                                onEditingByteChange(null)
                                                state.selectRangeTo(hoverIdx)
                                            }
                                        }
                                    },
                                    onDragEnd = { dragSelecting = false },
                                    onDragCancel = { dragSelecting = false },
                                )
                            }
                        } else {
                            base
                        }
                    },
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                items(rowIndices, key = { it }) { rowIdx ->
                    HexPageRow(
                        baseAddr = rowIdx * bytesPerRow,
                        bytesPerRow = bytesPerRow,
                        offsetWidth = offsetWidth,
                        cellWidth = cellWidth,
                        asciiWidth = asciiWidth,
                        cellFontSize = cellFontSize,
                        asciiFontSize = asciiFontSize,
                        memory = memory,
                        dirtyIndices = state.dirtyIndices,
                        selectedIndices = state.selectedIndices,
                        searchMatchedIndices = searchMatchedIndices,
                        activeSearchMatchRange = activeMatchRange,
                        isProtected = { idx ->
                            snapshot.protectionMap?.isProtected(idx) == true || state.isSecurityAreaAddress(idx)
                        },
                        isProtectableWritable = { idx ->
                            snapshot.cardType.is2WireFamily &&
                                idx in 0x00..0x1F &&
                                snapshot.protectionMap?.isProtected(idx) != true &&
                                !state.isSecurityAreaAddress(idx)
                        },
                        inlineEditingIndex = if (!isCompact) editingByteIndex else null,
                        onCellInteract = { idx, shiftPressed, ctrlPressed ->
                            when {
                                shiftPressed -> {
                                    onEditingByteChange(null)
                                    state.selectRangeTo(idx)
                                }
                                ctrlPressed -> {
                                    onEditingByteChange(null)
                                    state.toggleCellSelection(idx)
                                }
                                state.rangeSelectMode -> {
                                    onEditingByteChange(null)
                                    val anchor = state.selectionAnchorIndex
                                    if (state.selectedIndices.size == 1 && anchor != null && anchor != idx) {
                                        state.selectRangeTo(idx)
                                    } else {
                                        state.selectSingleCell(idx)
                                    }
                                }
                                else -> {
                                    state.selectSingleCell(idx)
                                    onEditingByteChange(if (isGridEditable && state.isByteEditable(idx)) idx else null)
                                }
                            }
                        },
                        onStopEdit = { idx -> if (editingByteIndex == idx) onEditingByteChange(null) },
                        onByteChange = state::updateByteHex,
                        onRegisterCellBounds = { idx, rect -> cellBoundsMap[idx] = rect },
                        onUnregisterCellBounds = { idx -> cellBoundsMap.remove(idx) },
                    )
                }
            }
        }
    }

    val modalIdx = if (isCompact) editingByteIndex else null
    if (modalIdx != null && modalIdx in memory.indices) {
        CompactByteEditDialog(
            state = state,
            snapshot = snapshot,
            memory = memory,
            byteIndex = modalIdx,
            onDismiss = { onEditingByteChange(null) },
        )
    }
}

@Composable
private fun CompactByteEditDialog(
    state: SleAppState,
    snapshot: CardSnapshot,
    memory: ByteArray,
    byteIndex: Int,
    onDismiss: () -> Unit,
) {
    val currentHex = (memory[byteIndex].toInt() and 0xFF).toHexByte()
    val originalHex = (snapshot.mainMemory[byteIndex].toInt() and 0xFF).toHexByte()
    var modalDraft by remember(byteIndex, currentHex) { mutableStateOf("") }
    val addrHex = byteIndex.toString(16).uppercase().padStart(4, '0')

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Byte 0x$addrHex ($byteIndex)", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Current: 0x$currentHex | Card: 0x$originalHex",
                    fontFamily = FontFamily.Monospace,
                )
                SleCompactInput(
                    value = modalDraft,
                    onValueChange = { raw ->
                        modalDraft = raw.uppercase()
                            .filter { it in '0'..'9' || it in 'A'..'F' }
                            .take(2)
                    },
                    placeholder = currentHex,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (byteIndex in state.dirtyIndices) {
                    SleButton(
                        text = "Reset to 0x$originalHex",
                        onClick = {
                            state.updateByteHex(byteIndex, originalHex)
                            onDismiss()
                        },
                    )
                }
            }
        },
        confirmButton = {
            SleButton(
                text = state.tr("dialog.ok"),
                enabled = modalDraft.isNotEmpty(),
                onClick = {
                    state.updateByteHex(byteIndex, modalDraft.padStart(2, '0'))
                    onDismiss()
                },
            )
        },
        dismissButton = {
            SleButton(
                text = state.tr("dialog.cancel"),
                onClick = onDismiss,
            )
        },
    )
}

@Composable
private fun HexGridHeader(
    bytesPerRow: Int,
    offsetWidth: Dp,
    cellWidth: Dp,
    asciiWidth: Dp,
) {
    val colors = LocalSleColors.current
    Row(
        modifier = Modifier
            .background(colors.inputBg)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(modifier = Modifier.width(offsetWidth).padding(end = 6.dp))
        for (col in 0 until bytesPerRow) {
            Text(
                text = col.toHexByte(),
                color = colors.hexHeaderText,
                fontWeight = FontWeight.Medium,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(cellWidth),
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = "ASCII",
            color = colors.hexHeaderText,
            fontWeight = FontWeight.Medium,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            modifier = Modifier.width(asciiWidth).padding(start = 6.dp),
        )
    }
}

@Composable
private fun HexPageRow(
    baseAddr: Int,
    bytesPerRow: Int,
    offsetWidth: Dp,
    cellWidth: Dp,
    asciiWidth: Dp,
    cellFontSize: TextUnit,
    asciiFontSize: TextUnit,
    memory: ByteArray,
    dirtyIndices: Set<Int>,
    selectedIndices: Set<Int>,
    searchMatchedIndices: Set<Int>,
    activeSearchMatchRange: IntRange?,
    isProtected: (Int) -> Boolean,
    isProtectableWritable: (Int) -> Boolean,
    inlineEditingIndex: Int?,
    onCellInteract: (Int, Boolean, Boolean) -> Unit,
    onStopEdit: (Int) -> Unit,
    onByteChange: (Int, String) -> Unit,
    onRegisterCellBounds: (Int, Rect) -> Unit,
    onUnregisterCellBounds: (Int) -> Unit,
) {
    val colors = LocalSleColors.current
    Row(
        modifier = Modifier.padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = baseAddr.toString(16).uppercase().padStart(4, '0'),
            color = colors.hexHeaderText,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            fontSize = 12.sp,
            textAlign = TextAlign.End,
            modifier = Modifier
                .width(offsetWidth)
                .padding(end = 8.dp, top = 3.dp, bottom = 3.dp),
        )

        for (col in 0 until bytesPerRow) {
            val idx = baseAddr + col
            if (idx >= memory.size) {
                Spacer(Modifier.width(cellWidth))
                continue
            }
            val valueHex = (memory[idx].toInt() and 0xFF).toHexByte()
            DisposableEffect(idx) {
                onDispose { onUnregisterCellBounds(idx) }
            }
            HexByteCell(
                hexValue = valueHex,
                cellWidth = cellWidth,
                fontSize = cellFontSize,
                isDirty = idx in dirtyIndices,
                isProtected = isProtected(idx),
                isProtectableWritable = isProtectableWritable(idx),
                isSelected = idx in selectedIndices,
                isSearchMatch = idx in searchMatchedIndices,
                isActiveSearchMatch = activeSearchMatchRange != null && idx in activeSearchMatchRange,
                isInlineEditing = inlineEditingIndex == idx,
                onInteract = { shift, ctrl -> onCellInteract(idx, shift, ctrl) },
                onDoneEditing = { onStopEdit(idx) },
                onCommit = { text -> onByteChange(idx, text) },
                onBoundsChanged = { rect -> onRegisterCellBounds(idx, rect) },
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        val asciiAnnotated = buildAnnotatedString {
            for (col in 0 until bytesPerRow) {
                val idx = baseAddr + col
                if (idx >= memory.size) break
                val b = memory[idx].toInt() and 0xFF
                val ch = if (b in 32..126) b.toChar() else '.'
                val isSel = idx in selectedIndices
                val isActMatch = activeSearchMatchRange != null && idx in activeSearchMatchRange
                val isMatch = idx in searchMatchedIndices
                val isDirty = idx in dirtyIndices
                val spanBg = when {
                    isActMatch -> colors.searchActiveBorder.copy(alpha = 0.45f)
                    isSel -> colors.selectedCellBg
                    isMatch -> colors.searchMatchBg
                    isDirty -> colors.changedCellBg
                    else -> Color.Transparent
                }
                val spanFg = if (isDirty && !isSel && !isMatch) colors.changedCellFg else colors.textPrimary
                if (spanBg != Color.Transparent) {
                    withStyle(SpanStyle(background = spanBg, color = spanFg, fontWeight = FontWeight.Bold)) {
                        append(ch)
                    }
                } else {
                    append(ch)
                }
            }
        }
        Text(
            text = asciiAnnotated,
            color = colors.textPrimary,
            fontFamily = FontFamily.Monospace,
            fontSize = asciiFontSize,
            maxLines = 1,
            modifier = Modifier.width(asciiWidth).padding(start = 6.dp),
        )
    }
}

@Composable
private fun HexByteCell(
    hexValue: String,
    cellWidth: Dp,
    fontSize: TextUnit,
    isDirty: Boolean,
    isProtected: Boolean,
    isProtectableWritable: Boolean,
    isSelected: Boolean,
    isSearchMatch: Boolean,
    isActiveSearchMatch: Boolean,
    isInlineEditing: Boolean,
    onInteract: (shiftPressed: Boolean, ctrlPressed: Boolean) -> Unit,
    onDoneEditing: () -> Unit,
    onCommit: (String) -> Unit,
    onBoundsChanged: (Rect) -> Unit,
) {
    val colors = LocalSleColors.current
    val bg = when {
        isSelected && isDirty -> colors.changedCellBg
        isDirty -> colors.changedCellBg
        isSelected -> colors.selectedCellBg
        isSearchMatch -> colors.searchMatchBg
        isProtected -> colors.protectedRed.copy(alpha = 0.16f)
        isProtectableWritable -> colors.paneBorder.copy(alpha = 0.70f)
        else -> Color.Transparent
    }
    val fg = when {
        isDirty -> colors.changedCellFg
        isProtected -> colors.protectedRed
        isSelected -> colors.textPrimary
        else -> colors.textPrimary
    }
    val weight = if (isDirty || isProtected || isSelected || isSearchMatch) FontWeight.Bold else FontWeight.Normal
    val borderColor = when {
        isInlineEditing -> Color(0xFF4AA3FF)
        isActiveSearchMatch -> colors.searchActiveBorder
        isSearchMatch -> colors.searchActiveBorder.copy(alpha = 0.7f)
        else -> Color.Transparent
    }
    val borderWidth = if (isInlineEditing || isActiveSearchMatch) 1.5.dp else 0.dp

    var lastModifiers by remember { mutableStateOf(PointerKeyboardModifiers(0)) }

    Box(
        modifier = Modifier
            .width(cellWidth)
            .padding(horizontal = 1.dp, vertical = 1.dp)
            .onGloballyPositioned { coords -> onBoundsChanged(coords.boundsInRoot()) }
            .background(bg, RoundedCornerShape(4.dp))
            .then(
                if (borderWidth > 0.dp) Modifier.border(borderWidth, borderColor, RoundedCornerShape(4.dp))
                else Modifier,
            )
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        if (ev.changes.any { it.pressed }) {
                            lastModifiers = ev.keyboardModifiers
                        }
                    }
                }
            }
            .clickable(enabled = !isInlineEditing) {
                val shift = lastModifiers.isShiftPressed
                val ctrl = lastModifiers.isCtrlPressed || lastModifiers.isMetaPressed
                onInteract(shift, ctrl)
            }
            .padding(vertical = 2.5.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (!isInlineEditing) {
            Text(
                text = hexValue,
                color = fg,
                fontFamily = FontFamily.Monospace,
                fontSize = fontSize,
                fontWeight = weight,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        } else {
            var draft by remember { mutableStateOf("") }
            var hadFocus by remember { mutableStateOf(false) }
            val focusRequester = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                runCatching { focusRequester.requestFocus() }
            }
            if (draft.isEmpty()) {
                Text(
                    text = hexValue,
                    color = fg.copy(alpha = 0.35f),
                    fontFamily = FontFamily.Monospace,
                    fontSize = fontSize,
                    fontWeight = weight,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
            BasicTextField(
                value = draft,
                onValueChange = { raw ->
                    val cleaned = raw.uppercase().filter { it in '0'..'9' || it in 'A'..'F' }.take(2)
                    draft = cleaned
                    if (cleaned.length == 2) {
                        onCommit(cleaned)
                        onDoneEditing()
                    }
                },
                singleLine = true,
                cursorBrush = SolidColor(fg),
                textStyle = TextStyle(
                    color = fg,
                    fontFamily = FontFamily.Monospace,
                    fontSize = fontSize,
                    fontWeight = weight,
                    textAlign = TextAlign.Center,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown) {
                            when (event.key) {
                                Key.Enter, Key.NumPadEnter -> {
                                    if (draft.length == 1) onCommit("0$draft")
                                    else if (draft.length == 2) onCommit(draft)
                                    onDoneEditing()
                                    true
                                }
                                Key.Escape -> {
                                    onDoneEditing()
                                    true
                                }
                                else -> false
                            }
                        } else {
                            false
                        }
                    }
                    .onFocusChanged { focusState ->
                        if (focusState.isFocused) {
                            hadFocus = true
                        } else if (hadFocus) {
                            if (draft.length == 1) onCommit("0$draft")
                            onDoneEditing()
                        }
                    },
            )
        }
    }
}
