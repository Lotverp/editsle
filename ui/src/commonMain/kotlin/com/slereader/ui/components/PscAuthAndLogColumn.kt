package com.slereader.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slereader.core.logging.LogLevel
import com.slereader.ui.state.SleAppState
import com.slereader.ui.theme.LocalSleColors

@Composable
internal fun PscAuthAndLogColumn(
    state: SleAppState,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxHeight(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PscAuthCard(state = state)
        ModernLogCard(
            state = state,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
    }
}

@Composable
internal fun PscAuthCard(
    state: SleAppState,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSleColors.current
    val cs = MaterialTheme.colorScheme
    val snapshot = state.sessionState.snapshot
    val isConnected = state.sessionState.isConnected
    val isBusy = state.sessionState.isBusy
    val isCardLive = isConnected && snapshot != null && snapshot.atr != null

    val cardType = state.effectiveCardType
    val byteCount = cardType.pscLengthBytes ?: 3
    val maxAttempts = cardType.maxErrorAttempts ?: 3
    val securityMem = snapshot?.securityMemory
    val attemptsRemaining = securityMem?.attemptsRemaining
    val isAuthenticated = snapshot?.isAuthenticated == true
    val isDark = state.themeMode == com.slereader.ui.platform.AppThemeMode.DARK

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(cs.surface)
            .border(1.dp, colors.paneBorder, RoundedCornerShape(12.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = state.trOr("title.psc_auth", "PSC Authentication"),
            color = colors.textPrimary,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
        if (isAuthenticated) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isDark) Color(0xFF14532D) else Color(0xFFDCFCE7))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
            ) {
                Text(
                    text = "✓ ${state.trOr("status.authenticated", "Authenticated")}",
                    color = if (isDark) Color(0xFFBBF7D0) else Color(0xFF15803D),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }

        if (!isAuthenticated) {
            // Byte 1 / Byte 2 / Byte 3 inputs
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (i in 0 until byteCount) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "${state.trOr("label.byte", "Byte")} ${i + 1}",
                            color = cs.onSurfaceVariant,
                            fontSize = 12.sp,
                        )
                        PscByteBox(
                            value = state.pscByteAt(i),
                            onValueChange = { state.updatePscByte(i, it) },
                            enabled = !isBusy,
                        )
                    }
                }
            }
        }

        // Attempts remaining row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = state.trOr("label.attempts_remaining", "Attempts remaining"),
                color = cs.onSurfaceVariant,
                fontSize = 12.5.sp,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                val dotCount = maxAttempts.coerceAtMost(8)
                for (i in 0 until dotCount) {
                    val dotColor = when {
                        attemptsRemaining == null -> colors.paneBorder
                        attemptsRemaining == 0 -> colors.protectedRed
                        i < attemptsRemaining && attemptsRemaining == 1 -> colors.pendingAmber
                        i < attemptsRemaining -> colors.pscOkGreen
                        else -> colors.paneBorder
                    }
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                }
                Spacer(modifier = Modifier.size(2.dp))
                Text(
                    text = if (attemptsRemaining != null) "$attemptsRemaining/$maxAttempts" else "—/$maxAttempts",
                    color = if (attemptsRemaining != null) colors.textPrimary else cs.onSurfaceVariant,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        if (!isAuthenticated) {
            // Primary Verify PSC button
            val verifyEnabled = isCardLive && !isBusy
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .alpha(if (verifyEnabled) 1f else 0.55f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(cs.primary)
                    .clickable(enabled = verifyEnabled) { state.authenticatePsc() },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = state.trOr("btn.verify_psc", "Verify PSC"),
                    color = cs.onPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        // Secondary buttons: Change PSC | Save to vault
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val changeEnabled = isCardLive && !isBusy
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
                    .alpha(if (changeEnabled) 1f else 0.55f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.buttonBg)
                    .border(1.dp, colors.buttonBorder, RoundedCornerShape(8.dp))
                    .clickable(enabled = changeEnabled) { state.requestChangePsc() }
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = state.trOr("btn.change_psc_short", "Change PSC"),
                    color = colors.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    lineHeight = 14.sp,
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.buttonBg)
                    .border(1.dp, colors.buttonBorder, RoundedCornerShape(8.dp))
                    .clickable { state.openAddPinDialog(prefillFromCurrentPsc = true) }
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = state.trOr("btn.save_to_vault", "Save to vault"),
                    color = colors.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    lineHeight = 14.sp,
                )
            }
        }

        val recoverEnabled = isCardLive && !isBusy
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .alpha(if (recoverEnabled) 1f else 0.55f)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.buttonBg)
                .border(1.dp, colors.buttonBorder, RoundedCornerShape(8.dp))
                .clickable(enabled = recoverEnabled) { state.obtainPscSafe() }
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = state.trOr("btn.obtain_psc", "Obtain PIN"),
                color = colors.textPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun PscByteBox(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
) {
    val colors = LocalSleColors.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.inputBg)
            .border(1.dp, colors.buttonBorder, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp),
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
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun ModernLogCard(
    state: SleAppState,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSleColors.current
    val cs = MaterialTheme.colorScheme
    val listState = rememberLazyListState()

    val lastLogId = state.logs.lastOrNull()?.id
    LaunchedEffect(lastLogId) {
        if (state.logs.isNotEmpty()) {
            listState.scrollToItem(state.logs.lastIndex)
        }
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(cs.surface)
            .border(1.dp, colors.paneBorder, RoundedCornerShape(12.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = state.trOr("title.log", "Log"),
            color = colors.textPrimary,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.SemiBold,
        )

        SelectionContainer(modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                items(state.logs.size, key = { state.logs[it].id }) { idx ->
                    val entry = state.logs[idx]
                    val rawTs = state.platform.formatTimestamp(entry.timestampEpochMs)
                    val shortTs = rawTs.take(8)
                    val msg = entry.message.trim()
                    val textColor = when (entry.level) {
                        LogLevel.ERROR -> colors.logError
                        LogLevel.SECURITY -> colors.logDefault
                        else -> colors.logDefault
                    }
                    Text(
                        text = "$shortTs $msg",
                        color = textColor,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                    )
                }
            }
        }
    }
}
