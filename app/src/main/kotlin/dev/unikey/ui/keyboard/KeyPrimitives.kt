package dev.unikey.ui.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.unikey.converter.input.KanaFlickKey
import dev.unikey.converter.model.FlickDirection
import dev.unikey.converter.model.KeyboardMode
import dev.unikey.converter.model.QuickSymbolSpec
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

data class FlickPreviewState(
    val text: String,
    val anchorRootCenterX: Float,
    val anchorRootTopY: Float,
)

@Composable
fun SimpleKey(
    label: String,
    modifier: Modifier = Modifier,
    subLabel: String? = null,
    palette: KeyboardPalette,
    isControl: Boolean = false,
    accentBackground: Color? = null,
    accentText: Color? = null,
    borderColor: Color? = null,
    fontSize: TextUnit = 18.sp,
    fontWeight: FontWeight = FontWeight.Medium,
    cornerRadius: Dp = 8.dp,
    hapticEnabled: Boolean = true,
    onTap: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val currentOnTap by rememberUpdatedState(onTap)
    val currentHaptic by rememberUpdatedState(hapticEnabled)
    var isPressed by remember { mutableStateOf(false) }

    val baseBg = accentBackground ?: if (isControl) palette.controlKeySurface else palette.keySurface
    val pressedBg = if (isControl) palette.controlKeyPressed else palette.keyPressed
    val textColor = accentText ?: palette.keyText
    val shape = RoundedCornerShape(cornerRadius)

    Box(
        modifier = modifier
            .padding(2.dp)
            .clip(shape)
            .background(if (isPressed) pressedBg else baseBg)
            .then(
                if (borderColor != null) Modifier.border(1.dp, borderColor, shape) else Modifier
            )
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    isPressed = true
                    if (currentHaptic) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    var releasedInside = false
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            val pos = change.position
                            val slop = 24f
                            releasedInside = pos.x >= -slop && pos.x <= size.width + slop &&
                                pos.y >= -slop && pos.y <= size.height + slop
                            change.consume()
                            break
                        }
                    }
                    isPressed = false
                    if (releasedInside) {
                        currentOnTap()
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = label,
                color = textColor,
                fontSize = fontSize,
                fontWeight = fontWeight,
                maxLines = 1,
                overflow = TextOverflow.Clip,
            )
            if (subLabel != null) {
                Text(
                    text = subLabel,
                    color = palette.keySubText,
                    fontSize = 9.sp,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Low-latency 5-way flick key for the 12-key Japanese Kana core.
 */
@Composable
fun KanaFlickKeyView(
    flickKey: KanaFlickKey,
    palette: KeyboardPalette,
    flickThresholdDp: Float,
    hapticEnabled: Boolean,
    onPreviewChange: (FlickPreviewState?) -> Unit,
    onCommit: (FlickDirection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val thresholdPx = with(density) { flickThresholdDp.dp.toPx() }
    val currentOnCommit by rememberUpdatedState(onCommit)
    val currentOnPreview by rememberUpdatedState(onPreviewChange)
    val currentHaptic by rememberUpdatedState(hapticEnabled)

    var isPressed by remember { mutableStateOf(false) }
    var activeDirection by remember { mutableStateOf(FlickDirection.CENTER) }
    var rootCenterX by remember { mutableStateOf(0f) }
    var rootTopY by remember { mutableStateOf(0f) }

    val shape = RoundedCornerShape(8.dp)

    Box(
        modifier = modifier
            .padding(2.dp)
            .onGloballyPositioned { coords ->
                val pos = coords.positionInRoot()
                rootCenterX = pos.x + coords.size.width / 2f
                rootTopY = pos.y
            }
            .clip(shape)
            .background(if (isPressed) palette.keyPressed else palette.keySurface)
            .pointerInput(flickKey, thresholdPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val startPos = down.position
                    isPressed = true
                    activeDirection = FlickDirection.CENTER
                    if (currentHaptic) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    currentOnPreview(
                        FlickPreviewState(
                            text = flickKey.resolve(FlickDirection.CENTER),
                            anchorRootCenterX = rootCenterX,
                            anchorRootTopY = rootTopY,
                        )
                    )

                    var finalDir = FlickDirection.CENTER
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        val delta = change.position - startPos
                        val nextDir = resolveDirection(delta, thresholdPx)
                        if (nextDir != finalDir) {
                            finalDir = nextDir
                            activeDirection = nextDir
                            currentOnPreview(
                                FlickPreviewState(
                                    text = flickKey.resolve(nextDir),
                                    anchorRootCenterX = rootCenterX,
                                    anchorRootTopY = rootTopY,
                                )
                            )
                        }
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                        change.consume()
                    }
                    isPressed = false
                    currentOnPreview(null)
                    currentOnCommit(finalDir)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = if (isPressed) flickKey.resolve(activeDirection) else flickKey.centerLabel,
                color = palette.keyText,
                fontSize = 18.sp,
                lineHeight = 20.sp,
                style = androidx.compose.ui.text.TextStyle(
                    platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
                ),
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
            Text(
                text = "${flickKey.left}${flickKey.up}${flickKey.right}${flickKey.down}",
                color = palette.keySubText.copy(alpha = 0.72f),
                fontSize = 8.sp,
                lineHeight = 10.sp,
                style = androidx.compose.ui.text.TextStyle(
                    platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
                ),
                maxLines = 1,
            )
        }
    }
}

/**
 * Compact invariant quick-symbol slot supporting tap + left/right/up flicks
 * (e.g., 「」 tap inserts pair with cursor inside; left flick inserts 「; right flick inserts 」).
 */
@Composable
fun QuickSymbolKeyView(
    spec: QuickSymbolSpec,
    mode: KeyboardMode,
    autoAsciiInAlpha: Boolean,
    palette: KeyboardPalette,
    flickThresholdDp: Float,
    hapticEnabled: Boolean,
    onPreviewChange: (FlickPreviewState?) -> Unit,
    onCommit: (FlickDirection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val thresholdPx = with(density) { (flickThresholdDp * 0.85f).dp.toPx() }
    val currentOnCommit by rememberUpdatedState(onCommit)
    val currentOnPreview by rememberUpdatedState(onPreviewChange)
    val currentHaptic by rememberUpdatedState(hapticEnabled)
    val currentMode by rememberUpdatedState(mode)
    val currentAutoAscii by rememberUpdatedState(autoAsciiInAlpha)

    var isPressed by remember { mutableStateOf(false) }
    var rootCenterX by remember { mutableStateOf(0f) }
    var rootTopY by remember { mutableStateOf(0f) }
    val label = spec.resolveLabel(mode, autoAsciiInAlpha)
    val shape = RoundedCornerShape(6.dp)

    Box(
        modifier = modifier
            .padding(horizontal = 1.5.dp, vertical = 2.dp)
            .onGloballyPositioned { coords ->
                val pos = coords.positionInRoot()
                rootCenterX = pos.x + coords.size.width / 2f
                rootTopY = pos.y
            }
            .clip(shape)
            .background(if (isPressed) palette.keyPressed else palette.controlKeySurface)
            .pointerInput(spec.id, thresholdPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val startPos = down.position
                    isPressed = true
                    if (currentHaptic) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    var dir = FlickDirection.CENTER
                    fun previewFor(d: FlickDirection): String =
                        spec.resolveAction(currentMode, d, currentAutoAscii).text

                    currentOnPreview(FlickPreviewState(previewFor(dir), rootCenterX, rootTopY))
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        val nextDir = resolveDirection(change.position - startPos, thresholdPx)
                        if (nextDir != dir) {
                            dir = nextDir
                            currentOnPreview(FlickPreviewState(previewFor(nextDir), rootCenterX, rootTopY))
                        }
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                        change.consume()
                    }
                    isPressed = false
                    currentOnPreview(null)
                    currentOnCommit(dir)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = palette.keyText,
            fontSize = if (label.length >= 2) 13.sp else 15.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

/**
 * Invariant Top-Right Delete key (⌫) shared at the exact same coordinates across all 4 modes.
 * - Tap: delete 1 char
 * - Long press: accelerated continuous deletion
 * - Left swipe: clear composing buffer / delete previous word
 */
@Composable
fun InvariantDeleteKey(
    palette: KeyboardPalette,
    hapticEnabled: Boolean,
    onTapDelete: () -> Unit,
    onSwipeLeftClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val swipeClearPx = with(density) { 44.dp.toPx() }

    val currentOnTap by rememberUpdatedState(onTapDelete)
    val currentOnSwipeClear by rememberUpdatedState(onSwipeLeftClear)
    val currentHaptic by rememberUpdatedState(hapticEnabled)

    var isPressed by remember { mutableStateOf(false) }
    var isSwipeClearArmed by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)

    Box(
        modifier = modifier
            .padding(2.dp)
            .clip(shape)
            .background(
                when {
                    isSwipeClearArmed -> Color(0xFFDC2626)
                    isPressed -> palette.controlKeyPressed
                    else -> palette.controlKeySurface
                }
            )
            .pointerInput(swipeClearPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val startPos = down.position
                    isPressed = true
                    isSwipeClearArmed = false
                    var repeated = false
                    var swipedClear = false

                    val repeatJob: Job = scope.launch {
                        delay(380L)
                        while (true) {
                            if (swipedClear) break
                            repeated = true
                            currentOnTap()
                            if (currentHaptic) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            delay(55L)
                        }
                    }

                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            val dx = change.position.x - startPos.x
                            if (!repeated && dx < -swipeClearPx) {
                                if (!swipedClear) {
                                    swipedClear = true
                                    isSwipeClearArmed = true
                                    repeatJob.cancel()
                                    if (currentHaptic) {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    }
                                }
                            } else if (swipedClear && dx >= -swipeClearPx * 0.6f) {
                                swipedClear = false
                                isSwipeClearArmed = false
                            }

                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            change.consume()
                        }
                    } finally {
                        repeatJob.cancel()
                    }

                    isPressed = false
                    val shouldClear = isSwipeClearArmed
                    isSwipeClearArmed = false

                    when {
                        shouldClear -> currentOnSwipeClear()
                        !repeated -> {
                            if (currentHaptic) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            currentOnTap()
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (isSwipeClearArmed) {
            Text(
                text = "クリア",
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            )
        } else {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Backspace,
                contentDescription = "削除",
                tint = palette.keyText,
                modifier = Modifier.fillMaxSize(0.45f),
            )
        }
    }
}

internal fun resolveDirection(delta: Offset, thresholdPx: Float): FlickDirection {
    val absX = abs(delta.x)
    val absY = abs(delta.y)
    if (absX < thresholdPx && absY < thresholdPx) return FlickDirection.CENTER
    return if (absX >= absY) {
        if (delta.x < 0f) FlickDirection.LEFT else FlickDirection.RIGHT
    } else {
        if (delta.y < 0f) FlickDirection.UP else FlickDirection.DOWN
    }
}
