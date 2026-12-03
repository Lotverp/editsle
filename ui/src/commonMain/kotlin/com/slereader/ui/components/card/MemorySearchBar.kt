package com.slereader.ui.components.card

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slereader.ui.components.SleButton
import com.slereader.ui.components.SleCompactInput
import com.slereader.ui.state.ReplaceMode
import com.slereader.ui.state.ReplacePadMode
import com.slereader.ui.state.SearchMode
import com.slereader.ui.state.SleAppState
import com.slereader.ui.theme.LocalSleColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MemorySearchBar(
    state: SleAppState,
    isCompact: Boolean,
    isGridEditable: Boolean,
    isBusy: Boolean,
    onDismissInlineEdit: () -> Unit,
) {
    val colors = LocalSleColors.current
    val searchFocusRequester = remember { FocusRequester() }
    val compactBtnPad = PaddingValues(horizontal = 10.dp, vertical = 5.dp)

    LaunchedEffect(state.searchFocusRequestCount) {
        if (state.searchFocusRequestCount > 0) {
            runCatching { searchFocusRequester.requestFocus() }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = state.trOr("label.find", "Find:"),
                color = colors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )

            ModeChip(
                text = "HEX",
                selected = state.searchMode == SearchMode.HEX,
                onClick = { state.updateSearchMode(SearchMode.HEX) },
            )
            ModeChip(
                text = "ASCII",
                selected = state.searchMode == SearchMode.ASCII,
                onClick = { state.updateSearchMode(SearchMode.ASCII) },
            )
            if (state.searchMode == SearchMode.ASCII) {
                ModeChip(
                    text = "Aa",
                    selected = state.searchCaseSensitive,
                    onClick = state::toggleSearchCaseSensitive,
                )
            }

            val searchPlaceholder = if (state.searchMode == SearchMode.HEX) {
                state.trOr("placeholder.search_hex", "Byte / Hex (e.g. 4A or A2 13)")
            } else {
                state.trOr("placeholder.search_ascii", "Text string (e.g. ADMIN)")
            }

            SleCompactInput(
                value = state.searchQuery,
                onValueChange = state::updateSearchQuery,
                placeholder = searchPlaceholder,
                monospace = state.searchMode == SearchMode.HEX,
                borderColor = if (state.searchFormatError) colors.protectedRed else null,
                onEnterPressed = state::nextSearchMatch,
                modifier = (if (isCompact) Modifier.width(165.dp) else Modifier.width(220.dp))
                    .focusRequester(searchFocusRequester),
            )

            if (state.searchQuery.isNotEmpty()) {
                val activeRange = state.activeSearchMatchRange
                val matchLabel = when {
                    state.searchFormatError -> state.trOr("label.invalid_hex", "Invalid HEX")
                    state.searchMatches.isEmpty() -> "0 / 0"
                    activeRange != null -> {
                        val addr = "0x${activeRange.first.toString(16).uppercase().padStart(4, '0')}"
                        "${state.activeSearchMatchIndex + 1}/${state.searchMatches.size} ($addr)"
                    }
                    else -> "0 / ${state.searchMatches.size}"
                }
                val matchColor = if (state.searchFormatError || state.searchMatches.isEmpty()) {
                    colors.protectedRed
                } else {
                    colors.textPrimary
                }
                Text(
                    text = matchLabel,
                    color = matchColor,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            SleButton(
                text = state.trOr("btn.prev_match", "◀"),
                onClick = state::prevSearchMatch,
                enabled = state.searchMatches.isNotEmpty(),
                padding = compactBtnPad,
            )
            SleButton(
                text = state.trOr("btn.next_match", "▶"),
                onClick = state::nextSearchMatch,
                enabled = state.searchMatches.isNotEmpty(),
                padding = compactBtnPad,
            )

            if (state.activeSearchMatchRange != null && isGridEditable) {
                SleButton(
                    text = state.trOr("btn.select_match", "Select Match"),
                    onClick = {
                        onDismissInlineEdit()
                        state.selectActiveSearchMatch()
                    },
                    padding = compactBtnPad,
                )
            }

            if (state.searchQuery.isNotEmpty()) {
                SleButton(
                    text = "✕",
                    onClick = state::clearSearch,
                    padding = compactBtnPad,
                )
            }

            if (isGridEditable) {
                val multiLabel = state.trOr("btn.multi_select", "Multi-Select")
                ModeChip(
                    text = if (state.rangeSelectMode) "✓ $multiLabel" else multiLabel,
                    selected = state.rangeSelectMode,
                    onClick = {
                        onDismissInlineEdit()
                        state.rangeSelectMode = !state.rangeSelectMode
                    },
                )
            }
        }

        val showReplaceBar = isGridEditable && (state.selectedIndices.size > 1 || state.rangeSelectMode)
        if (showReplaceBar) {
            var padMenuExpanded by remember { mutableStateOf(false) }
            val selectionCount = state.selectedIndices.size
            val summary = state.selectionSummary()

            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.selectedCellBg.copy(alpha = 0.35f), RoundedCornerShape(4.dp))
                    .border(1.dp, colors.selectedCellBorder, RoundedCornerShape(4.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (selectionCount > 0) {
                        "${state.trOr("label.selected", "Selected:")} $selectionCount [$summary]"
                    } else {
                        state.trOr("msg.select_cells_hint", "Select start & end cells (or Shift+Click / Drag)")
                    },
                    color = colors.textPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )

                ModeChip(
                    text = "ASCII",
                    selected = state.replaceMode == ReplaceMode.ASCII,
                    onClick = { state.replaceMode = ReplaceMode.ASCII },
                )
                ModeChip(
                    text = "HEX",
                    selected = state.replaceMode == ReplaceMode.HEX,
                    onClick = { state.replaceMode = ReplaceMode.HEX },
                )

                val replacePlaceholder = if (state.replaceMode == ReplaceMode.ASCII) {
                    state.trOr("placeholder.replace_ascii", "Replacement string...")
                } else {
                    state.trOr("placeholder.replace_hex", "Hex bytes (e.g. 00 or 41 42)...")
                }

                SleCompactInput(
                    value = state.replaceInput,
                    onValueChange = { state.replaceInput = it },
                    placeholder = replacePlaceholder,
                    enabled = !isBusy && selectionCount > 0,
                    monospace = true,
                    onEnterPressed = {
                        onDismissInlineEdit()
                        state.applyReplaceToSelection(repeatFill = false)
                    },
                    modifier = if (isCompact) Modifier.width(160.dp) else Modifier.width(210.dp),
                )

                Box {
                    SleButton(
                        text = "${state.replacePadMode.label} ▼",
                        onClick = { padMenuExpanded = !padMenuExpanded },
                        enabled = !isBusy,
                        padding = compactBtnPad,
                    )
                    DropdownMenu(
                        expanded = padMenuExpanded,
                        onDismissRequest = { padMenuExpanded = false },
                        containerColor = colors.buttonBg,
                    ) {
                        ReplacePadMode.entries.forEach { padOption ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (padOption == state.replacePadMode) "✓ ${padOption.label}" else "   ${padOption.label}",
                                        color = colors.textPrimary,
                                    )
                                },
                                onClick = {
                                    padMenuExpanded = false
                                    state.replacePadMode = padOption
                                },
                            )
                        }
                    }
                }

                SleButton(
                    text = state.trOr("btn.apply_replace", "Replace"),
                    onClick = {
                        onDismissInlineEdit()
                        state.applyReplaceToSelection(repeatFill = false)
                    },
                    enabled = !isBusy && selectionCount > 0 && (state.replaceInput.isNotEmpty() || state.replacePadMode != ReplacePadMode.NONE),
                    padding = compactBtnPad,
                )

                SleButton(
                    text = state.trOr("btn.repeat_fill", "Fill All"),
                    onClick = {
                        onDismissInlineEdit()
                        state.applyReplaceToSelection(repeatFill = true)
                    },
                    enabled = !isBusy && selectionCount > 0 && state.replaceInput.isNotEmpty(),
                    padding = compactBtnPad,
                )

                if (selectionCount > 0) {
                    SleButton(
                        text = state.trOr("btn.clear_selection", "Clear"),
                        onClick = {
                            onDismissInlineEdit()
                            state.clearSelection()
                        },
                        padding = compactBtnPad,
                    )
                }
            }
        }
    }
}

@Composable
private fun ModeChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalSleColors.current
    val bg = if (selected) colors.selectedCellBg else colors.buttonBg
    val border = if (selected) colors.selectedCellBorder else colors.buttonBorder
    Box(
        modifier = Modifier
            .background(bg, RoundedCornerShape(4.dp))
            .border(1.dp, border, RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = colors.textPrimary,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}
