package com.slereader.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slereader.ui.state.SavedPinEntry
import com.slereader.ui.state.SleAppState
import com.slereader.ui.theme.LocalSleColors

@Composable
internal fun SavedPinsPanel(
    state: SleAppState,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSleColors.current
    val cs = MaterialTheme.colorScheme

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(cs.surface)
            .border(1.dp, colors.paneBorder, RoundedCornerShape(12.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = state.trOr("title.saved_pins", "Saved Passwords"),
            color = colors.textPrimary,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.SemiBold,
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(state.savedPins, key = { it.id }) { entry ->
                val isSelected = entry.id == state.selectedPinId
                val isRevealed = entry.id in state.revealedPinIds
                SavedPinCard(
                    entry = entry,
                    isSelected = isSelected,
                    isRevealed = isRevealed,
                    lastUsedText = state.formatPinLastUsed(entry.lastUsedEpochMs),
                    onSelect = { state.selectSavedPin(entry) },
                    onUse = { state.useSavedPin(entry) },
                    onEdit = { state.openEditPinDialog(entry) },
                    onToggleReveal = { state.togglePinVisibility(entry.id) },
                    onDelete = { state.requestDeleteSavedPin(entry) },
                )
            }
        }

        // Bottom Add Password button + hint
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.buttonBg)
                    .border(1.dp, colors.buttonBorder, RoundedCornerShape(8.dp))
                    .clickable { state.openAddPinDialog(prefillFromCurrentPsc = false) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = state.trOr("btn.add_pin", "+ Add Password"),
                    color = colors.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            Text(
                text = state.trOr("label.vault_protected_hint", "Local saved passwords database."),
                color = cs.onSurfaceVariant,
                fontSize = 11.sp,
                lineHeight = 14.sp,
            )
        }
    }
}

@Composable
private fun SavedPinCard(
    entry: SavedPinEntry,
    isSelected: Boolean,
    isRevealed: Boolean,
    lastUsedText: String,
    onSelect: () -> Unit,
    onUse: () -> Unit,
    onEdit: () -> Unit,
    onToggleReveal: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalSleColors.current
    val cs = MaterialTheme.colorScheme
    val borderColor = if (isSelected) cs.primary else colors.paneBorder
    val borderWidth = if (isSelected) 1.5.dp else 1.dp
    val cardBg = if (isSelected) cs.primary.copy(alpha = 0.05f) else colors.inputBg

    val maskedText = if (entry.cardType.pscLengthBytes == 2) "••••" else "••••  ••"
    val displayPin = if (isRevealed) entry.pscHex else maskedText

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(cardBg)
            .border(borderWidth, borderColor, RoundedCornerShape(10.dp))
            .clickable(onClick = onSelect)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                text = entry.label,
                color = colors.textPrimary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 6.dp),
            )
            Text(
                text = entry.cardType.displayName,
                color = cs.onSurfaceVariant,
                fontSize = 11.sp,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = displayPin,
                color = colors.textPrimary,
                fontFamily = if (isRevealed) FontFamily.Monospace else FontFamily.Default,
                fontSize = if (isRevealed) 13.sp else 14.sp,
                letterSpacing = if (isRevealed) 0.5.sp else 1.5.sp,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PencilIcon(
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier
                        .size(15.dp)
                        .clickable(onClick = onEdit),
                )
                EyeIcon(
                    revealed = isRevealed,
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier
                        .size(18.dp)
                        .clickable(onClick = onToggleReveal),
                )
                TrashIcon(
                    tint = colors.protectedRed,
                    modifier = Modifier
                        .size(16.dp)
                        .clickable(onClick = onDelete),
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = lastUsedText,
                color = cs.onSurfaceVariant,
                fontSize = 11.sp,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(cs.primary)
                    .clickable(onClick = onUse)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Use",
                    color = cs.onPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun TrashIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.095f
        // Lid bar + handle
        drawLine(color = tint, start = Offset(w * 0.14f, h * 0.24f), end = Offset(w * 0.86f, h * 0.24f), strokeWidth = stroke)
        drawLine(color = tint, start = Offset(w * 0.36f, h * 0.13f), end = Offset(w * 0.64f, h * 0.13f), strokeWidth = stroke)
        drawLine(color = tint, start = Offset(w * 0.36f, h * 0.13f), end = Offset(w * 0.36f, h * 0.24f), strokeWidth = stroke)
        drawLine(color = tint, start = Offset(w * 0.64f, h * 0.13f), end = Offset(w * 0.64f, h * 0.24f), strokeWidth = stroke)
        // Bin body
        val bin = Path().apply {
            moveTo(w * 0.22f, h * 0.24f)
            lineTo(w * 0.28f, h * 0.88f)
            lineTo(w * 0.72f, h * 0.88f)
            lineTo(w * 0.78f, h * 0.24f)
        }
        drawPath(path = bin, color = tint, style = Stroke(width = stroke))
        // Vertical ribs
        drawLine(color = tint, start = Offset(w * 0.42f, h * 0.40f), end = Offset(w * 0.44f, h * 0.74f), strokeWidth = stroke * 0.85f)
        drawLine(color = tint, start = Offset(w * 0.58f, h * 0.40f), end = Offset(w * 0.56f, h * 0.74f), strokeWidth = stroke * 0.85f)
    }
}

@Composable
private fun PencilIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.15f, h * 0.85f)
            lineTo(w * 0.22f, h * 0.60f)
            lineTo(w * 0.70f, h * 0.12f)
            lineTo(w * 0.88f, h * 0.30f)
            lineTo(w * 0.40f, h * 0.78f)
            close()
        }
        drawPath(path = path, color = tint, style = Stroke(width = w * 0.10f))
        drawLine(
            color = tint,
            start = Offset(w * 0.60f, h * 0.22f),
            end = Offset(w * 0.78f, h * 0.40f),
            strokeWidth = w * 0.09f,
        )
    }
}

@Composable
private fun EyeIcon(
    revealed: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.08f, h * 0.5f)
            cubicTo(w * 0.28f, h * 0.20f, w * 0.72f, h * 0.20f, w * 0.92f, h * 0.5f)
            cubicTo(w * 0.72f, h * 0.80f, w * 0.28f, h * 0.80f, w * 0.08f, h * 0.5f)
            close()
        }
        drawPath(path = path, color = tint, style = Stroke(width = w * 0.09f))
        drawCircle(
            color = tint,
            radius = w * 0.14f,
            center = Offset(w * 0.5f, h * 0.5f),
            style = Stroke(width = w * 0.09f),
        )
        if (revealed) {
            drawLine(
                color = tint,
                start = Offset(w * 0.18f, h * 0.82f),
                end = Offset(w * 0.82f, h * 0.18f),
                strokeWidth = w * 0.09f,
            )
        }
    }
}
