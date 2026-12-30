package dev.unikey.ui.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
    selectedIndex: Int,
    isExpanded: Boolean,
    inlineAutofillState: InlineAutofillState,
    isPasswordField: Boolean,
    isZenzaiLoaded: Boolean,
    isNeuralPending: Boolean,
    palette: KeyboardPalette,
    onCandidateClick: (Int) -> Unit,
    onToggleExpand: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val accent = mode.accentColor(palette.isDark)
    val accentBg = mode.accentContainerColor(palette.isDark)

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

        if (candidates.isNotEmpty()) {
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CandidateExpandedPanel(
    mode: KeyboardMode,
    candidates: List<Candidate>,
    selectedIndex: Int,
    palette: KeyboardPalette,
    height: Dp = 220.dp,
    onCandidateClick: (Int) -> Unit,
) {
    val accent = mode.accentColor(palette.isDark)
    val accentBg = mode.accentContainerColor(palette.isDark)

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
                    )
                }
            }
        }
    }
}

@Composable
private fun CandidateChip(
    candidate: Candidate,
    isFirst: Boolean,
    isSelected: Boolean,
    accent: Color,
    accentBg: Color,
    palette: KeyboardPalette,
    filledByDefault: Boolean = false,
    onClick: () -> Unit,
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
                if (candidate.isPartial) {
                    Modifier.border(1.dp, palette.keySubText.copy(alpha = 0.25f), shape)
                } else {
                    Modifier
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
            .clickable(onClick = onClick)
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
