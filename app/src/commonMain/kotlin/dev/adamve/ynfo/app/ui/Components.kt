// Shared retro widgets: LEDs, glow panels, scanlines, buttons, inputs.
package dev.adamve.ynfo.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.adamve.ynfo.app.theme.LocalRetroPalette
import dev.adamve.ynfo.app.theme.RetroShape

/** Full-screen CRT scanline + vignette overlay. */
@Composable
fun ScanlineOverlay(modifier: Modifier = Modifier) {
    val palette = LocalRetroPalette.current
    Canvas(modifier = modifier.fillMaxSize()) {
        val lineStep = 4.dp.toPx()
        var y = 0f
        while (y < size.height) {
            drawLine(
                color = palette.cyan.copy(alpha = 0.03f),
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1f,
            )
            y += lineStep
        }
    }
}

/** Status LED with a bracketed label, e.g. ● [OK]. */
@Composable
fun LedDot(
    color: Color,
    label: String,
    modifier: Modifier = Modifier,
) {
    val palette = LocalRetroPalette.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier
                .size(9.dp)
                .shadow(4.dp, CircleShape, ambientColor = color, spotColor = color)
                .background(color, CircleShape),
        )
        Text(
            "[$label]",
            style =
                TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    letterSpacing = 2.sp,
                    color = palette.cyanDim,
                ),
        )
    }
}

/** Bordered panel with faint outer glow, like a phosphor LCD segment. */
@Composable
fun GlowPanel(
    modifier: Modifier = Modifier,
    accent: Color = LocalRetroPalette.current.cyan,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Column(
        modifier =
            modifier
                .shadow(
                    elevation = 6.dp,
                    shape = RetroShape,
                    ambientColor = accent.copy(alpha = 0.25f),
                    spotColor = accent.copy(alpha = 0.25f),
                ).background(LocalRetroPalette.current.panel, RetroShape)
                .border(1.dp, accent.copy(alpha = 0.55f), RetroShape)
                .padding(12.dp),
        content = content,
    )
}

@Composable
fun RetroButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val palette = LocalRetroPalette.current
    Box(
        modifier =
            modifier
                .border(1.dp, if (enabled) palette.cyan else palette.unavailable, RetroShape)
                .background(if (enabled) palette.cyan.copy(alpha = 0.08f) else Color.Transparent, RetroShape)
                .clickable(enabled = enabled) { onClick() }
                .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(
            text.uppercase(),
            style =
                TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    letterSpacing = 2.sp,
                    color = if (enabled) palette.cyan else palette.unavailable,
                ),
        )
    }
}

@Composable
fun RetroInput(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    password: Boolean = false,
    autoFocus: Boolean = false,
    imeAction: ImeAction = ImeAction.Done,
    onSubmit: () -> Unit = {},
) {
    val palette = LocalRetroPalette.current
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(autoFocus) {
        if (autoFocus) focusRequester.requestFocus()
    }
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier =
            modifier
                .focusRequester(focusRequester)
                .border(1.dp, palette.cyanDim, RetroShape)
                .background(palette.background, RetroShape)
                .padding(10.dp),
        singleLine = true,
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions =
            KeyboardOptions(
                // Full keyboard, not a digits-only keypad: CTAP PINs and
                // OpenPGP passphrases may contain any printable character -
                // NumberPassword made alphanumeric secrets impossible to type,
                // so the key correctly rejected whatever partial value got
                // submitted (CTAP_EXCEPTION PIN_INVALID).
                keyboardType = if (password) KeyboardType.Password else KeyboardType.Text,
                imeAction = imeAction,
            ),
        keyboardActions = KeyboardActions(onDone = { onSubmit() }),
        cursorBrush = SolidColor(palette.cyan),
        textStyle =
            TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = 14.sp,
                color = palette.cyan,
            ),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) {
                    Text(
                        "> ",
                        color = palette.cyanDim,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                inner()
            }
        },
    )
}

/** Small uppercase tag, e.g. capability chips. */
@Composable
fun RetroChip(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = LocalRetroPalette.current.cyanDim,
) {
    Box(
        modifier =
            modifier
                .border(1.dp, color.copy(alpha = 0.6f), RetroShape)
                .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text,
            style =
                TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    letterSpacing = 1.sp,
                    color = color,
                ),
        )
    }
}
