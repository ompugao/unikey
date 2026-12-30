package dev.unikey.ui.keyboard

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.unikey.converter.model.KeyboardMode
import dev.unikey.ime.InlineAutofillState
import dev.unikey.ime.InputController
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.roundToInt

/**
 * Root Compose view for the Unikey Invariant Shell keyboard.
 */
@Composable
fun UnikeyKeyboardRoot(
    controller: InputController,
    inlineAutofillStateFlow: StateFlow<InlineAutofillState>,
    onOpenSettings: () -> Unit,
    onPaste: () -> Unit,
) {
    val state by controller.uiState.collectAsState()
    val inlineAutofillState by inlineAutofillStateFlow.collectAsState()
    val palette = rememberKeyboardPalette()
    val density = LocalDensity.current
    val keyHaptics = rememberKeyHaptics(level = state.settings.hapticLevel)

    val accentColor by animateColorAsState(
        targetValue = state.mode.accentColor(palette.isDark),
        animationSpec = tween(durationMillis = 120),
        label = "modeAccentColor",
    )

    // Android gesture navigation renders IME dismiss (⌄) and switcher (🌐) buttons slightly above
    // the raw navigationBars inset (or overflowing into the bottom of inputView when inset == 0dp).
    val systemNavBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomSafeHeight = when {
        systemNavBottom >= 44.dp -> systemNavBottom + 8.dp
        systemNavBottom > 0.dp -> maxOf(systemNavBottom + 24.dp, 48.dp)
        else -> 28.dp
    }

    var previewState by remember { mutableStateOf<FlickPreviewState?>(null) }
    var rootOriginX by remember { mutableStateOf(0f) }
    var rootOriginY by remember { mutableStateOf(0f) }
    var rootWidthPx by remember { mutableStateOf(0) }

    CompositionLocalProvider(LocalKeyHaptics provides keyHaptics) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.background)
                .onGloballyPositioned { coords ->
                    val pos = coords.positionInRoot()
                    rootOriginX = pos.x
                    rootOriginY = pos.y
                    rootWidthPx = coords.size.width
                },
        ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 1. Fixed Candidate Bar + Left Mode Badge (40dp)
            CandidateBar(
                mode = state.mode,
                candidates = state.candidates,
                nextWordCandidates = state.nextWordCandidates,
                alphaSuggestCandidates = state.alphaSuggestCandidates,
                inspectedCandidate = state.inspectedCandidate,
                selectedIndex = state.selectedCandidateIndex,
                isExpanded = state.isCandidateExpanded,
                inlineAutofillState = inlineAutofillState,
                isPasswordField = state.fieldPolicy.isPasswordField,
                isZenzaiLoaded = state.isZenzaiLoaded,
                isNeuralPending = state.isNeuralPending,
                hapticEnabled = state.settings.hapticFeedbackEnabled,
                palette = palette,
                onCandidateClick = controller::onCandidateSelected,
                onCandidateLongClick = controller::onCandidateLongPress,
                onNextWordClick = controller::onNextWordSelected,
                onAlphaSuggestClick = controller::onAlphaSuggestSelected,
                onForgetInspected = controller::onForgetInspectedCandidate,
                onDismissInspected = controller::dismissCandidateAction,
                onToggleExpand = controller::toggleCandidateExpanded,
                onOpenSettings = onOpenSettings,
            )

            // 2. Full-width 2dp Mode Accent Line for unmistakable peripheral visibility
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(accentColor),
            )

            if (state.isCandidateExpanded && state.candidates.isNotEmpty()) {
                // Expanded candidate browser occupying the exact same 220dp (36dp + 184dp) footprint
                CandidateExpandedPanel(
                    mode = state.mode,
                    candidates = state.candidates,
                    selectedIndex = state.selectedCandidateIndex,
                    hapticEnabled = state.settings.hapticFeedbackEnabled,
                    palette = palette,
                    height = 220.dp,
                    onCandidateClick = controller::onCandidateSelected,
                    onCandidateLongClick = controller::onCandidateLongPress,
                )
            } else {
                // 3. Invariant 10-slot Quick-Symbol Bar (36dp)
                QuickSymbolBar(
                    mode = state.mode,
                    autoAsciiInAlpha = state.settings.autoAsciiQuickPunctuation,
                    flickThresholdDp = state.settings.flickThresholdDp,
                    hapticEnabled = state.settings.hapticFeedbackEnabled,
                    palette = palette,
                    onPreviewChange = { previewState = it },
                    onQuickSymbol = controller::onQuickSymbol,
                )

                // 4. Swappable 4-row Core (184dp) with Invariant Top-Right Delete Key (⌫)
                when (state.mode) {
                    KeyboardMode.KANA -> Kana12KeyCore(
                        canUndo = state.canUndo,
                        isComposing = state.isComposing,
                        flickThresholdDp = state.settings.flickThresholdDp,
                        hapticEnabled = state.settings.hapticFeedbackEnabled,
                        palette = palette,
                        onPreviewChange = { previewState = it },
                        onFlick = controller::onKanaFlick,
                        onCycleModifier = controller::onCycleKanaModifier,
                        onCycleScript = controller::onCycleScript,
                        onUndo = controller::onUndoTap,
                        onCursorStep = controller::onCursorMoveSteps,
                        onPaste = onPaste,
                        onFullWidthSpace = { controller.onDirectTextCommit("　") },
                        onDeleteTap = controller::onBackspaceTap,
                        onDeleteSwipeClear = controller::onBackspaceSwipeClear,
                    )

                    KeyboardMode.ALPHA -> QwertyCore(
                        shiftState = state.shiftState,
                        hapticEnabled = state.settings.hapticFeedbackEnabled,
                        palette = palette,
                        onAlphaTap = controller::onAlphaKey,
                        onDirectCommit = controller::onDirectTextCommit,
                        onShiftTap = controller::onShiftTap,
                        onDeleteTap = controller::onBackspaceTap,
                        onDeleteSwipeClear = controller::onBackspaceSwipeClear,
                    )

                    KeyboardMode.NUMBER -> NumPadCore(
                        hapticEnabled = state.settings.hapticFeedbackEnabled,
                        palette = palette,
                        onDirectCommit = controller::onDirectTextCommit,
                        onSymbolAction = controller::onSymbolAction,
                        onDeleteTap = controller::onBackspaceTap,
                        onDeleteSwipeClear = controller::onBackspaceSwipeClear,
                    )

                    KeyboardMode.SYMBOL -> SymbolGridCore(
                        selectedCategory = state.symbolCategory,
                        hapticEnabled = state.settings.hapticFeedbackEnabled,
                        palette = palette,
                        onSelectCategory = controller::selectSymbolCategory,
                        onSymbolAction = controller::onSymbolAction,
                        onDeleteTap = controller::onBackspaceTap,
                        onDeleteSwipeClear = controller::onBackspaceSwipeClear,
                    )

                    KeyboardMode.EMOJI -> EmojiGridCore(
                        selectedCategory = state.emojiCategory,
                        recentEmojis = state.recentEmojis,
                        hapticEnabled = state.settings.hapticFeedbackEnabled,
                        palette = palette,
                        onSelectCategory = controller::selectEmojiCategory,
                        onEmojiTap = controller::onEmojiTap,
                        onDeleteTap = controller::onBackspaceTap,
                        onDeleteSwipeClear = controller::onBackspaceSwipeClear,
                    )
                }
            }

            // 5. Invariant Bottom Dock (48dp) — Manual-only direct mode tabs + Space swipe + Enter
            InvariantBottomDock(
                activeMode = state.mode,
                isComposing = state.isComposing,
                enterLabel = state.effectiveEnterLabel,
                hapticEnabled = state.settings.hapticFeedbackEnabled,
                palette = palette,
                onSelectMode = controller::selectMode,
                onSpaceTap = controller::onSpaceTap,
                onCursorSwipeSteps = controller::onCursorMoveSteps,
                onEnterTap = controller::onEnterTap,
            )

            // 6. Dedicated bottom clearance tray for system IME dismiss (⌄) and switcher (🌐) buttons
            Spacer(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(bottomSafeHeight),
            )
        }

        // Floating flick preview balloon rendered above active key
        previewState?.let { preview ->
            val bubbleSizePx = with(density) { 46.dp.toPx() }
            val verticalGapPx = with(density) { 8.dp.toPx() }
            val localX = (preview.anchorRootCenterX - rootOriginX - bubbleSizePx / 2f)
                .coerceIn(4f, (rootWidthPx - bubbleSizePx - 4f).coerceAtLeast(4f))
            val localY = (preview.anchorRootTopY - rootOriginY - bubbleSizePx - verticalGapPx)
                .coerceAtLeast(4f)

            Box(
                modifier = Modifier
                    .offset { IntOffset(localX.roundToInt(), localY.roundToInt()) }
                    .size(46.dp)
                    .shadow(6.dp, RoundedCornerShape(12.dp))
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.popupSurface),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = preview.text,
                    color = palette.popupText,
                    fontSize = if (preview.text.length >= 2) 18.sp else 24.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
    }
}
