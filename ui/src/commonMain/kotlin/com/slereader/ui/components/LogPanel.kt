package com.slereader.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slereader.core.logging.LogEntry
import com.slereader.core.logging.LogLevel
import com.slereader.ui.state.SleAppState
import com.slereader.ui.theme.LocalSleColors

@Composable
fun LogPanel(
    state: SleAppState,
    softWrap: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSleColors.current
    val listState = rememberLazyListState()

    val lastLogId = state.logs.lastOrNull()?.id
    LaunchedEffect(lastLogId) {
        if (state.logs.isNotEmpty()) {
            listState.scrollToItem(state.logs.lastIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.logBg)
            .border(1.dp, colors.protectionCellBorder)
            .padding(6.dp),
    ) {
        state.platform.logFilePath?.let { path ->
            SelectionContainer {
                Text(
                    text = "Log file: $path",
                    fontFamily = FontFamily.Monospace,
                    fontSize = if (softWrap) 12.sp else 13.sp,
                    color = colors.logDefault,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                )
            }
            HorizontalDivider(color = colors.protectionCellBorder, modifier = Modifier.padding(bottom = 4.dp))
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            SelectionContainer(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(state.logs.size, key = { state.logs[it].id }) { index ->
                        val entry = state.logs[index]
                        LogLine(
                            entry = entry,
                            timestamp = state.platform.formatTimestamp(entry.timestampEpochMs),
                            softWrap = softWrap,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LogLine(
    entry: LogEntry,
    timestamp: String,
    softWrap: Boolean,
) {
    val colors = LocalSleColors.current
    val msg = entry.message.trim()
    val color = when {
        entry.level == LogLevel.ERROR || "Error" in msg || "ERROR" in msg -> colors.logError
        entry.level == LogLevel.APDU_TX || msg.startsWith("<<") -> colors.logTx
        entry.level == LogLevel.APDU_RX || msg.startsWith(">>") || "DATA" in msg -> colors.logRx
        entry.level == LogLevel.SECURITY || entry.level == LogLevel.WRITE || "PSC" in msg || "PIN" in msg -> colors.logPsc
        else -> colors.logDefault
    }

    Text(
        text = "[$timestamp] $msg",
        fontFamily = FontFamily.Monospace,
        fontSize = if (softWrap) 13.sp else 14.sp,
        lineHeight = if (softWrap) 19.sp else 20.sp,
        softWrap = softWrap,
        color = color,
        modifier = Modifier.padding(vertical = 2.dp),
    )
}
