package dev.unikey.ui.keyboard

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.unikey.converter.model.Candidate
import dev.unikey.converter.model.CandidateSource
import dev.unikey.converter.model.KeyboardMode
import dev.unikey.ime.InlineAutofillState

@Composable
fun CandidateBar(
    mode: KeyboardMode,
    candidates: List<Candidate>,
    nextWordCandidates: List<Candidate>,
    alphaSuggestCandidates: List<Candidate>,
    inspectedCandidate: Candidate?,
    selectedIndex: Int,
    isExpanded: Boolean,
    inlineAutofillState: InlineAutofillState,
    isPasswordField: Boolean,
    isZenzaiLoaded: Boolean,
    isNeuralPending: Boolean,
    hapticEnabled: Boolean,
    palette: KeyboardPalette,
    onCandidateClick: (Int) -> Unit,
    onCandidateLongClick: (Candidate) -> Unit,
    onNextWordClick: (Int) -> Unit,
    onAlphaSuggestClick: (Int) -> Unit,
    onForgetInspected: () -> Unit,
    onDismissInspected: () -> Unit,
    onToggleExpand: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val accent = mode.accentColor(palette.isDark)
    val accentBg = mode.accentContainerColor(palette.isDark)
    val haptics = LocalKeyHaptics.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .background(palette.headerSurface)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Fixed-position Mode Badge on the far left for instant peripheral-vision clarity
        Box(
            modifier = Modifier
                .size(width = 32.dp, height = 26.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(accentBg),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = mode.badgeLabel,
                color = accent,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        Spacer(modifier = Modifier.width(6.dp))

        when {
            inspectedCandidate != null -> {
                CandidateActionStrip(
                    candidate = inspectedCandidate,
                    accent = accent,
                    accentBg = accentBg,
                    palette = palette,
                    modifier = Modifier.weight(1f),
                    onForget = onForgetInspected,
                    onEditInSettings = {
                        onDismissInspected()
                        onOpenSettings()
                    },
                    onDismiss = onDismissInspected,
                )
            }

            candidates.isNotEmpty() -> {
                LazyRow(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalAlignment = Alignment.CenterVertically,
                    contentPadding = PaddingValues(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(candidates) { idx, cand ->
                        CandidateChip(
                            candidate = cand,
                            isFirst = idx == 0,
                            isSelected = idx == selectedIndex,
                            accent = accent,
                            accentBg = accentBg,
                            palette = palette,
                            onClick = { onCandidateClick(idx) },
                            onLongClick = {
                                if (hapticEnabled) haptics.swipeClearArmed()
                                onCandidateLongClick(cand)
                            },
                        )
                    }
                }
            }

            alphaSuggestCandidates.isNotEmpty() -> {
                LazyRow(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalAlignment = Alignment.CenterVertically,
                    contentPadding = PaddingValues(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(alphaSuggestCandidates) { idx, cand ->
                        CandidateChip(
                            candidate = cand,
                            isFirst = idx == 0,
                            isSelected = false,
                            accent = accent,
                            accentBg = accentBg,
                            palette = palette,
                            filledByDefault = true,
                            subtleAccentBorder = true,
                            onClick = { onAlphaSuggestClick(idx) },
                            onLongClick = {
                                if (hapticEnabled) haptics.swipeClearArmed()
                                onCandidateLongClick(cand)
                            },
                        )
                    }
                }
            }

            inlineAutofillState.isNotEmpty -> {
                InlineAutofillStrip(
                    state = inlineAutofillState,
                    modifier = Modifier.weight(1f),
                )
            }

            nextWordCandidates.isNotEmpty() -> {
                LazyRow(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalAlignment = Alignment.CenterVertically,
                    contentPadding = PaddingValues(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(nextWordCandidates) { idx, cand ->
                        CandidateChip(
                            candidate = cand,
                            isFirst = false,
                            isSelected = false,
                            accent = accent,
                            accentBg = accentBg,
                            palette = palette,
                            filledByDefault = true,
                            onClick = { onNextWordClick(idx) },
                            onLongClick = {
                                if (hapticEnabled) haptics.swipeClearArmed()
                                onCandidateLongClick(cand)
                            },
                        )
                    }
                }
            }

            else -> {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isPasswordField) {
                        Text(
                            text = "パスワード入力",
                            color = palette.keySubText,
                            fontSize = 11.sp,
                            maxLines = 1,
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (isZenzaiLoaded) Color(0xFF22C55E) else palette.keySubText.copy(alpha = 0.5f))
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isZenzaiLoaded) "Zenzai ON" else "辞書モード",
                            color = palette.keySubText,
                            fontSize = 11.sp,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        if (inspectedCandidate == null && candidates.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isExpanded) accentBg else Color.Transparent)
                    .clickable(onClick = onToggleExpand),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isExpanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = if (isExpanded) "候補一覧を閉じる" else "候補一覧を開く",
                    tint = if (isExpanded) accent else palette.keySubText,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        if (inspectedCandidate == null) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onOpenSettings),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Settings,
                    contentDescription = "設定",
                    tint = palette.keySubText,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun CandidateActionStrip(
    candidate: Candidate,
    accent: Color,
    accentBg: Color,
    palette: KeyboardPalette,
    modifier: Modifier = Modifier,
    onForget: () -> Unit,
    onEditInSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val canForget = candidate.source == CandidateSource.USER_HISTORY ||
        candidate.source == CandidateSource.NEXT_WORD ||
        candidate.source == CandidateSource.ALPHA_SUGGEST

    Row(
        modifier = modifier.fillMaxHeight(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = candidate.text,
            color = palette.keyText,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )

        if (canForget) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFFDC2626).copy(alpha = if (palette.isDark) 0.28f else 0.14f))
                    .clickable(onClick = onForget)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "学習削除",
                    color = if (palette.isDark) Color(0xFFFCA5A5) else Color(0xFFB91C1C),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(accentBg)
                .clickable(onClick = onEditInSettings)
                .padding(horizontal = 10.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "編集",
                color = accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }

        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = "閉じる",
                tint = palette.keySubText,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CandidateExpandedPanel(
    mode: KeyboardMode,
    candidates: List<Candidate>,
    selectedIndex: Int,
    hapticEnabled: Boolean,
    palette: KeyboardPalette,
    height: Dp = 220.dp,
    onCandidateClick: (Int) -> Unit,
    onCandidateLongClick: (Candidate) -> Unit,
) {
    val accent = mode.accentColor(palette.isDark)
    val accentBg = mode.accentContainerColor(palette.isDark)
    val haptics = LocalKeyHaptics.current

    val fullIndexed = candidates.withIndex().filter { !it.value.isPartial }
    val partialIndexed = candidates.withIndex().filter { it.value.isPartial }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .background(palette.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            fullIndexed.forEach { (idx, cand) ->
                CandidateChip(
                    candidate = cand,
                    isFirst = idx == 0,
                    isSelected = idx == selectedIndex,
                    accent = accent,
                    accentBg = accentBg,
                    palette = palette,
                    filledByDefault = true,
                    onClick = { onCandidateClick(idx) },
                    onLongClick = {
                        if (hapticEnabled) haptics.swipeClearArmed()
                        onCandidateLongClick(cand)
                    },
                )
            }
        }

        if (partialIndexed.isNotEmpty()) {
            Text(
                text = "部分変換",
                color = palette.keySubText,
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 2.dp, start = 2.dp),
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                partialIndexed.forEach { (idx, cand) ->
                    CandidateChip(
                        candidate = cand,
                        isFirst = false,
                        isSelected = idx == selectedIndex,
                        accent = accent,
                        accentBg = accentBg,
                        palette = palette,
                        filledByDefault = true,
                        onClick = { onCandidateClick(idx) },
                        onLongClick = {
                            if (hapticEnabled) haptics.swipeClearArmed()
                            onCandidateLongClick(cand)
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CandidateChip(
    candidate: Candidate,
    isFirst: Boolean,
    isSelected: Boolean,
    accent: Color,
    accentBg: Color,
    palette: KeyboardPalette,
    filledByDefault: Boolean = false,
    subtleAccentBorder: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val isZenzai = candidate.source == CandidateSource.ZENZAI
    val underlineColor = accent.copy(alpha = 0.75f)
    val shape = RoundedCornerShape(8.dp)
    val bgColor = when {
        isSelected -> accentBg
        isFirst || filledByDefault -> palette.keySurface
        else -> Color.Transparent
    }

    Box(
        modifier = Modifier
            .clip(shape)
            .background(bgColor)
            .then(
                when {
                    subtleAccentBorder -> Modifier.border(1.dp, accent.copy(alpha = 0.35f), shape)
                    candidate.isPartial -> Modifier.border(1.dp, palette.keySubText.copy(alpha = 0.25f), shape)
                    else -> Modifier
                }
            )
            .drawBehind {
                if (isZenzai) {
                    val strokeH = 2.dp.toPx()
                    val hInset = 8.dp.toPx()
                    drawRoundRect(
                        color = underlineColor,
                        topLeft = androidx.compose.ui.geometry.Offset(hInset, size.height - strokeH),
                        size = androidx.compose.ui.geometry.Size(
                            (size.width - hInset * 2f).coerceAtLeast(0f),
                            strokeH,
                        ),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(strokeH / 2f),
                    )
                }
            }
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = candidate.text,
                color = if (isSelected) accent else palette.keyText,
                fontSize = 15.sp,
                fontWeight = if (isFirst || isSelected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
            )
            if (candidate.isPartial) {
                Text(
                    text = "…",
                    color = palette.keySubText,
                    fontSize = 12.sp,
                    maxLines = 1,
                )
            }
        }
    }
}
