package dev.unikey.ui.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.unikey.converter.model.KeyboardMode
import kotlin.math.abs

/**
 * Invariant Bottom Dock (48dp) with 100% pixel-identical coordinates across ALL 5 modes:
 * [かな 13%] [英字 13%] [123 12%] [記号 12%] [☺ 11%] [空白/変換 21% (swipe cursor)] [⏎ 18%]
 */
@Composable
fun InvariantBottomDock(
    activeMode: KeyboardMode,
    isComposing: Boolean,
    enterLabel: String,
    hapticEnabled: Boolean,
    palette: KeyboardPalette,
    onSelectMode: (KeyboardMode) -> Unit,
    onSpaceTap: () -> Unit,
    onCursorSwipeSteps: (Int) -> Unit,
    onEnterTap: () -> Unit,
) {
    val activeAccent = activeMode.accentColor(palette.isDark)
    val activeContainer = activeMode.accentContainerColor(palette.isDark)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .background(palette.background)
            .padding(horizontal = 3.dp, vertical = 2.dp),
    ) {
        ModeTabButton(
            mode = KeyboardMode.KANA,
            selected = activeMode == KeyboardMode.KANA,
            palette = palette,
            hapticEnabled = hapticEnabled,
            onClick = { onSelectMode(KeyboardMode.KANA) },
            modifier = Modifier
                .weight(13f)
                .fillMaxHeight(),
        )
        ModeTabButton(
            mode = KeyboardMode.ALPHA,
            selected = activeMode == KeyboardMode.ALPHA,
            palette = palette,
            hapticEnabled = hapticEnabled,
            onClick = { onSelectMode(KeyboardMode.ALPHA) },
            modifier = Modifier
                .weight(13f)
                .fillMaxHeight(),
        )
        ModeTabButton(
            mode = KeyboardMode.NUMBER,
            selected = activeMode == KeyboardMode.NUMBER,
            palette = palette,
            hapticEnabled = hapticEnabled,
            onClick = { onSelectMode(KeyboardMode.NUMBER) },
            modifier = Modifier
                .weight(12f)
                .fillMaxHeight(),
        )
        ModeTabButton(
            mode = KeyboardMode.SYMBOL,
            selected = activeMode == KeyboardMode.SYMBOL,
            palette = palette,
            hapticEnabled = hapticEnabled,
            onClick = { onSelectMode(KeyboardMode.SYMBOL) },
            modifier = Modifier
                .weight(12f)
                .fillMaxHeight(),
        )
        ModeTabButton(
            mode = KeyboardMode.EMOJI,
            selected = activeMode == KeyboardMode.EMOJI,
            palette = palette,
            hapticEnabled = hapticEnabled,
            onClick = { onSelectMode(KeyboardMode.EMOJI) },
            modifier = Modifier
                .weight(11f)
                .fillMaxHeight(),
        )

        SpaceSwipeKey(
            label = if (isComposing) "変換" else "空白",
            palette = palette,
            hapticEnabled = hapticEnabled,
            onTap = onSpaceTap,
            onSwipeCursorSteps = onCursorSwipeSteps,
            modifier = Modifier
                .weight(21f)
                .fillMaxHeight(),
        )

        SimpleKey(
            label = enterLabel,
            palette = palette,
            isControl = true,
            accentBackground = if (isComposing) activeAccent else activeContainer,
            accentText = if (isComposing) Color.White else activeAccent,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            hapticEnabled = hapticEnabled,
            onTap = onEnterTap,
            modifier = Modifier
                .weight(18f)
                .fillMaxHeight(),
        )
    }
}

@Composable
private fun ModeTabButton(
    mode: KeyboardMode,
    selected: Boolean,
    palette: KeyboardPalette,
    hapticEnabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = mode.accentColor(palette.isDark)
    val accentBg = mode.accentContainerColor(palette.isDark)

    SimpleKey(
        label = mode.tabLabel,
        palette = palette,
        isControl = true,
        accentBackground = if (selected) accentBg else palette.controlKeySurface,
        accentText = if (selected) accent else palette.keySubText,
        borderColor = if (selected) accent.copy(alpha = 0.85f) else null,
        fontSize = if (mode == KeyboardMode.EMOJI) 16.sp else 12.sp,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        hapticEnabled = hapticEnabled,
        onTap = onClick,
        modifier = modifier,
    )
}

@Composable
private fun SpaceSwipeKey(
    label: String,
    palette: KeyboardPalette,
    hapticEnabled: Boolean,
    onTap: () -> Unit,
    onSwipeCursorSteps: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val stepPx = with(density) { 18.dp.toPx() }
    val dragStartPx = with(density) { 14.dp.toPx() }

    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnSwipe by rememberUpdatedState(onSwipeCursorSteps)
    val currentHaptic by rememberUpdatedState(hapticEnabled)

    var isPressed by remember { mutableStateOf(false) }
    var isSwipingCursor by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)

    Box(
        modifier = modifier
            .padding(2.dp)
            .clip(shape)
            .background(if (isPressed) palette.keyPressed else palette.keySurface)
            .then(
                if (isSwipingCursor) Modifier.border(1.dp, palette.keySubText, shape) else Modifier
            )
            .pointerInput(stepPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val startX = down.position.x
                    var lastStepAnchorX = startX
                    var movedCursor = false
                    isPressed = true
                    isSwipingCursor = false

                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        val currentX = change.position.x

                        if (!movedCursor && abs(currentX - startX) >= dragStartPx) {
                            movedCursor = true
                            isSwipingCursor = true
                            lastStepAnchorX = currentX
                        }

                        if (movedCursor) {
                            val diff = currentX - lastStepAnchorX
                            val steps = (diff / stepPx).toInt()
                            if (steps != 0) {
                                lastStepAnchorX += steps * stepPx
                                currentOnSwipe(steps)
                                if (currentHaptic) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            }
                        }

                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                        change.consume()
                    }

                    isPressed = false
                    isSwipingCursor = false
                    if (!movedCursor) {
                        if (currentHaptic) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        currentOnTap()
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (isSwipingCursor) "◀ カーソル ▶" else label,
            color = if (isSwipingCursor) palette.keyText else palette.keySubText,
            fontSize = if (isSwipingCursor) 11.sp else 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}
