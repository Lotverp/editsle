package com.slereader.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slereader.ui.theme.LocalSleColors

@Composable
fun SleButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
) {
    val colors = LocalSleColors.current
    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.45f)
            .background(colors.buttonBg, RoundedCornerShape(4.dp))
            .border(1.dp, colors.buttonBorder, RoundedCornerShape(4.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(padding),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = colors.textPrimary,
            fontSize = 15.sp,
            maxLines = 1,
        )
    }
}

@Composable
fun SleCompactInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    enabled: Boolean = true,
    monospace: Boolean = true,
    borderColor: Color? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    onEnterPressed: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSleColors.current
    Box(
        modifier = modifier
            .height(36.dp)
            .background(colors.inputBg, RoundedCornerShape(3.dp))
            .border(1.dp, borderColor ?: colors.buttonBorder, RoundedCornerShape(3.dp))
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) {
            Text(
                text = placeholder,
                color = colors.textPrimary.copy(alpha = 0.45f),
                fontSize = 15.sp,
                fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
                maxLines = 1,
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = true,
            visualTransformation = visualTransformation,
            cursorBrush = SolidColor(colors.textPrimary),
            textStyle = TextStyle(
                color = colors.textPrimary,
                fontSize = 15.sp,
                fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.CenterStart)
                .let { base ->
                    if (onEnterPressed != null) {
                        base.onPreviewKeyEvent { event ->
                            if (
                                event.type == KeyEventType.KeyDown &&
                                (event.key == Key.Enter || event.key == Key.NumPadEnter)
                            ) {
                                onEnterPressed()
                                true
                            } else {
                                false
                            }
                        }
                    } else {
                        base
                    }
                },
        )
    }
}
