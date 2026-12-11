package com.slereader.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slereader.core.model.CardType
import com.slereader.core.model.ChipData
import com.slereader.core.model.SecurityMemory
import com.slereader.core.protocol.toHexString
import com.slereader.ui.state.SleAppState
import com.slereader.ui.theme.LocalSleColors

@Composable
fun ChipInfoTab(
    state: SleAppState,
    modifier: Modifier = Modifier,
) {
    val snapshot = state.sessionState.snapshot
    val colors = LocalSleColors.current
    if (snapshot == null) {
        Box(modifier = modifier.fillMaxSize())
        return
    }

    val info = snapshot.chipInfo
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        GroupBoxCard(title = state.tr("group.atr")) {
            KeyValueLine(state.tr("label.atr"), info.atrHex ?: "")
        }

        GroupBoxCard(title = state.tr("group.chip")) {
            KeyValueLine(state.tr("label.detected_type"), info.detectedType.displayName)
            info.headerItems.forEach { item -> ChipDataLine(item, state::tr) }
        }

        GroupBoxCard(title = state.tr("group.manufacturer")) {
            info.manufacturerItems.forEach { item -> ChipDataLine(item, state::tr) }
        }

        GroupBoxCard(title = state.tr("group.ic_info")) {
            info.icItems.forEach { item -> ChipDataLine(item, state::tr) }
        }

        GroupBoxCard(title = state.tr("group.dir_info")) {
            info.dirItems.forEach { item -> ChipDataLine(item, state::tr) }
        }

        GroupBoxCard(title = state.tr("group.security_memory")) {
            val sm = info.securityMemory
            if (sm != null) {
                SecurityMemoryLines(
                    cardType = info.detectedType,
                    sm = sm,
                    tr = state::tr,
                )
            } else {
                Text(
                    text = state.tr("log.chip_info_unavailable"),
                    color = colors.textPrimary,
                    fontSize = 13.sp,
                )
            }
        }
    }
}

@Composable
private fun SecurityMemoryLines(
    cardType: CardType,
    sm: SecurityMemory,
    tr: (String) -> String,
) {
    KeyValueLine(tr("label.raw"), sm.rawBytes.toHexString(" "))
    AttemptsRemainingRow(cardType = cardType, attemptsRemaining = sm.attemptsRemaining, tr = tr)

    if (sm.rawPscBytes.isNotEmpty()) {
        PscMemoryRow(
            pscHex = sm.rawPscBytes.toHexString(" "),
            isAllFf = sm.rawPscBytes.all { it == 0xFF.toByte() },
            label = tr("label.psc_mem"),
        )
    }
}

@Composable
private fun AttemptsRemainingRow(
    cardType: CardType,
    attemptsRemaining: Int,
    tr: (String) -> String,
) {
    val colors = LocalSleColors.current
    val attemptsColor = when {
        attemptsRemaining >= 3 -> Color(0xFF7DFF7D)
        attemptsRemaining == 2 -> Color(0xFFFFDD7D)
        attemptsRemaining == 1 -> Color(0xFFFFB84D)
        else -> Color(0xFFFF4D4D)
    }
    val attemptsLabel = if (cardType.is3WireFamily) {
        tr("label.chv1") + tr("label.attempts_left")
    } else {
        tr("label.attempts_left")
    }

    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = attemptsLabel,
            color = colors.textPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            modifier = Modifier.weight(0.42f),
        )
        Box(modifier = Modifier.weight(0.58f), contentAlignment = Alignment.CenterStart) {
            Text(
                text = "$attemptsRemaining",
                color = Color.Black,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                modifier = Modifier
                    .background(attemptsColor)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun PscMemoryRow(
    pscHex: String,
    isAllFf: Boolean,
    label: String,
) {
    val colors = LocalSleColors.current
    val textColor = if (isAllFf) Color.Black else colors.textPrimary
    val valueModifier = if (isAllFf) {
        Modifier.background(Color(0xFFFFDD7D)).padding(horizontal = 8.dp, vertical = 4.dp)
    } else {
        Modifier
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = colors.textPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            modifier = Modifier.weight(0.42f),
        )
        Box(modifier = Modifier.weight(0.58f), contentAlignment = Alignment.CenterStart) {
            Text(
                text = pscHex,
                color = textColor,
                fontFamily = FontFamily.Monospace,
                fontSize = 15.sp,
                modifier = valueModifier,
            )
        }
    }
}

@Composable
private fun ChipDataLine(
    item: ChipData,
    tr: (String) -> String,
) {
    val desc = buildString {
        if (item.extraSuffix.isNotEmpty()) append(item.extraSuffix).append(" ")
        if (item.descKey.isNotEmpty()) append(tr(item.descKey))
    }.trim()
    val rendered = if (desc.isNotEmpty()) "${item.value} – $desc" else item.value
    KeyValueLine("${tr(item.nameKey)}:", rendered)
}

@Composable
private fun GroupBoxCard(
    title: String,
    content: @Composable () -> Unit,
) {
    val colors = LocalSleColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, colors.paneBorder, RoundedCornerShape(4.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = title,
            color = colors.textPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            modifier = Modifier.padding(bottom = 6.dp),
        )
        content()
    }
}

@Composable
private fun KeyValueLine(label: String, value: String) {
    val colors = LocalSleColors.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = colors.textPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            modifier = Modifier.weight(0.42f),
        )
        Text(
            text = value,
            color = colors.textPrimary,
            fontSize = 15.sp,
            modifier = Modifier.weight(0.58f),
        )
    }
}
