package dev.unikey.ui.keyboard

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.unikey.converter.input.KanaFlickKey
import dev.unikey.converter.model.FlickDirection
import dev.unikey.converter.model.KeyboardMode
import dev.unikey.converter.model.QuickSymbolAction
import dev.unikey.ime.EmojiCatalog
import dev.unikey.ime.EmojiCategory
import dev.unikey.ime.ShiftState
import dev.unikey.ime.SymbolCatalog
import dev.unikey.ime.SymbolCategory

private val CORE_HEIGHT = 184.dp
private const val TOP_RIGHT_DELETE_WEIGHT = 16f

/**
 * Kana 12-key flick core (4 rows x 5 columns).
 * Row 1 Right = InvariantDeleteKey (weight 16/100) — identical coordinates in all 4 modes.
 */
@Composable
fun Kana12KeyCore(
    canUndo: Boolean,
    isComposing: Boolean,
    flickThresholdDp: Float,
    hapticEnabled: Boolean,
    palette: KeyboardPalette,
    onPreviewChange: (FlickPreviewState?) -> Unit,
    onFlick: (KanaFlickKey, FlickDirection) -> Unit,
    onCycleModifier: () -> Unit,
    onCycleScript: () -> Unit,
    onUndo: () -> Unit,
    onCursorStep: (Int) -> Unit,
    onPaste: () -> Unit,
    onFullWidthSpace: () -> Unit,
    onDeleteTap: () -> Unit,
    onDeleteSwipeClear: () -> Unit,
) {
    val accent = KeyboardMode.KANA.accentColor(palette.isDark)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(CORE_HEIGHT)
            .padding(horizontal = 3.dp),
    ) {
        // Row 1: [戻す 16%] [あ 22.6%] [か 22.7%] [さ 22.7%] [⌫ 16%]
        Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
            SimpleKey(
                label = "戻す",
                palette = palette,
                isControl = true,
                accentText = if (canUndo) accent else palette.keySubText.copy(alpha = 0.5f),
                fontSize = 13.sp,
                hapticEnabled = hapticEnabled,
                onTap = onUndo,
                modifier = Modifier.weight(16f).fillMaxHeight(),
            )
            KanaFlickKeyView(
                flickKey = KanaFlickKey.A,
                palette = palette,
                flickThresholdDp = flickThresholdDp,
                hapticEnabled = hapticEnabled,
                onPreviewChange = onPreviewChange,
                onCommit = { onFlick(KanaFlickKey.A, it) },
                modifier = Modifier.weight(22.6f).fillMaxHeight(),
            )
            KanaFlickKeyView(
                flickKey = KanaFlickKey.KA,
                palette = palette,
                flickThresholdDp = flickThresholdDp,
                hapticEnabled = hapticEnabled,
                onPreviewChange = onPreviewChange,
                onCommit = { onFlick(KanaFlickKey.KA, it) },
                modifier = Modifier.weight(22.7f).fillMaxHeight(),
            )
            KanaFlickKeyView(
                flickKey = KanaFlickKey.SA,
                palette = palette,
                flickThresholdDp = flickThresholdDp,
                hapticEnabled = hapticEnabled,
                onPreviewChange = onPreviewChange,
                onCommit = { onFlick(KanaFlickKey.SA, it) },
                modifier = Modifier.weight(22.7f).fillMaxHeight(),
            )
            InvariantDeleteKey(
                palette = palette,
                hapticEnabled = hapticEnabled,
                onTapDelete = onDeleteTap,
                onSwipeLeftClear = onDeleteSwipeClear,
                modifier = Modifier.weight(TOP_RIGHT_DELETE_WEIGHT).fillMaxHeight(),
            )
        }

        // Row 2: [← 16%] [た] [な] [は] [→ 16%]
        Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
            SimpleKey(
                label = "←",
                palette = palette,
                isControl = true,
                fontSize = 16.sp,
                hapticEnabled = hapticEnabled,
                onTap = { onCursorStep(-1) },
                modifier = Modifier.weight(16f).fillMaxHeight(),
            )
            KanaFlickKeyView(
                flickKey = KanaFlickKey.TA,
                palette = palette,
                flickThresholdDp = flickThresholdDp,
                hapticEnabled = hapticEnabled,
                onPreviewChange = onPreviewChange,
                onCommit = { onFlick(KanaFlickKey.TA, it) },
                modifier = Modifier.weight(22.6f).fillMaxHeight(),
            )
            KanaFlickKeyView(
                flickKey = KanaFlickKey.NA,
                palette = palette,
                flickThresholdDp = flickThresholdDp,
                hapticEnabled = hapticEnabled,
                onPreviewChange = onPreviewChange,
                onCommit = { onFlick(KanaFlickKey.NA, it) },
                modifier = Modifier.weight(22.7f).fillMaxHeight(),
            )
            KanaFlickKeyView(
                flickKey = KanaFlickKey.HA,
                palette = palette,
                flickThresholdDp = flickThresholdDp,
                hapticEnabled = hapticEnabled,
                onPreviewChange = onPreviewChange,
                onCommit = { onFlick(KanaFlickKey.HA, it) },
                modifier = Modifier.weight(22.7f).fillMaxHeight(),
            )
            SimpleKey(
                label = "→",
                palette = palette,
                isControl = true,
                fontSize = 16.sp,
                hapticEnabled = hapticEnabled,
                onTap = { onCursorStep(1) },
                modifier = Modifier.weight(16f).fillMaxHeight(),
            )
        }

        // Row 3: [カナ 16%] [ま] [や] [ら] [貼付 16%]
        Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
            SimpleKey(
                label = "カナ",
                palette = palette,
                isControl = true,
                accentText = if (isComposing) palette.keyText else palette.keySubText.copy(alpha = 0.5f),
                fontSize = 13.sp,
                hapticEnabled = hapticEnabled,
                onTap = onCycleScript,
                modifier = Modifier.weight(16f).fillMaxHeight(),
            )
            KanaFlickKeyView(
                flickKey = KanaFlickKey.MA,
                palette = palette,
                flickThresholdDp = flickThresholdDp,
                hapticEnabled = hapticEnabled,
                onPreviewChange = onPreviewChange,
                onCommit = { onFlick(KanaFlickKey.MA, it) },
                modifier = Modifier.weight(22.6f).fillMaxHeight(),
            )
            KanaFlickKeyView(
                flickKey = KanaFlickKey.YA,
                palette = palette,
                flickThresholdDp = flickThresholdDp,
                hapticEnabled = hapticEnabled,
                onPreviewChange = onPreviewChange,
                onCommit = { onFlick(KanaFlickKey.YA, it) },
                modifier = Modifier.weight(22.7f).fillMaxHeight(),
            )
            KanaFlickKeyView(
                flickKey = KanaFlickKey.RA,
                palette = palette,
                flickThresholdDp = flickThresholdDp,
                hapticEnabled = hapticEnabled,
                onPreviewChange = onPreviewChange,
                onCommit = { onFlick(KanaFlickKey.RA, it) },
                modifier = Modifier.weight(22.7f).fillMaxHeight(),
            )
            SimpleKey(
                label = "貼付",
                palette = palette,
                isControl = true,
                fontSize = 12.sp,
                hapticEnabled = hapticEnabled,
                onTap = onPaste,
                modifier = Modifier.weight(16f).fillMaxHeight(),
            )
        }

        // Row 4: [ー〜 16%] [゛゜小] [わ] [、。?!] [全空白 16%]
        Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
            KanaFlickKeyView(
                flickKey = KanaFlickKey.DASH,
                palette = palette,
                flickThresholdDp = flickThresholdDp,
                hapticEnabled = hapticEnabled,
                onPreviewChange = onPreviewChange,
                onCommit = { onFlick(KanaFlickKey.DASH, it) },
                modifier = Modifier.weight(16f).fillMaxHeight(),
            )
            SimpleKey(
                label = "゛゜小",
                palette = palette,
                isControl = false,
                fontSize = 14.sp,
                hapticEnabled = hapticEnabled,
                onTap = onCycleModifier,
                modifier = Modifier.weight(22.6f).fillMaxHeight(),
            )
            KanaFlickKeyView(
                flickKey = KanaFlickKey.WA,
                palette = palette,
                flickThresholdDp = flickThresholdDp,
                hapticEnabled = hapticEnabled,
                onPreviewChange = onPreviewChange,
                onCommit = { onFlick(KanaFlickKey.WA, it) },
                modifier = Modifier.weight(22.7f).fillMaxHeight(),
            )
            KanaFlickKeyView(
                flickKey = KanaFlickKey.PUNCT,
                palette = palette,
                flickThresholdDp = flickThresholdDp,
                hapticEnabled = hapticEnabled,
                onPreviewChange = onPreviewChange,
                onCommit = { onFlick(KanaFlickKey.PUNCT, it) },
                modifier = Modifier.weight(22.7f).fillMaxHeight(),
            )
            SimpleKey(
                label = "全空白",
                palette = palette,
                isControl = true,
                fontSize = 11.sp,
                hapticEnabled = hapticEnabled,
                onTap = onFullWidthSpace,
                modifier = Modifier.weight(16f).fillMaxHeight(),
            )
        }
    }
}

/**
 * English QWERTY core with dedicated top number row (4 rows).
 * Row 1 Right = InvariantDeleteKey (weight 16/100) — identical coordinates in all 4 modes.
 */
@Composable
fun QwertyCore(
    shiftState: ShiftState,
    hapticEnabled: Boolean,
    palette: KeyboardPalette,
    onAlphaTap: (String) -> Unit,
    onDirectCommit: (String) -> Unit,
    onShiftTap: () -> Unit,
    onDeleteTap: () -> Unit,
    onDeleteSwipeClear: () -> Unit,
) {
    val isUpper = shiftState != ShiftState.OFF
    val accent = KeyboardMode.ALPHA.accentColor(palette.isDark)
    val accentBg = KeyboardMode.ALPHA.accentContainerColor(palette.isDark)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(CORE_HEIGHT)
            .padding(horizontal = 3.dp),
    ) {
        // Row 1: 1..0 (84%) + [⌫ 16%]
        Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
            listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0").forEach { digit ->
                SimpleKey(
                    label = digit,
                    palette = palette,
                    isControl = true,
                    fontSize = 15.sp,
                    cornerRadius = 6.dp,
                    hapticEnabled = hapticEnabled,
                    onTap = { onDirectCommit(digit) },
                    modifier = Modifier.weight(8.4f).fillMaxHeight(),
                )
            }
            InvariantDeleteKey(
                palette = palette,
                hapticEnabled = hapticEnabled,
                onTapDelete = onDeleteTap,
                onSwipeLeftClear = onDeleteSwipeClear,
                modifier = Modifier.weight(TOP_RIGHT_DELETE_WEIGHT).fillMaxHeight(),
            )
        }

        // Row 2: q w e r t y u i o p
        Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
            listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p").forEach { letter ->
                SimpleKey(
                    label = if (isUpper) letter.uppercase() else letter,
                    palette = palette,
                    fontSize = 18.sp,
                    cornerRadius = 6.dp,
                    hapticEnabled = hapticEnabled,
                    onTap = { onAlphaTap(letter) },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
        }

        // Row 3: a s d f g h j k l '
        Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
            listOf("a", "s", "d", "f", "g", "h", "j", "k", "l").forEach { letter ->
                SimpleKey(
                    label = if (isUpper) letter.uppercase() else letter,
                    palette = palette,
                    fontSize = 18.sp,
                    cornerRadius = 6.dp,
                    hapticEnabled = hapticEnabled,
                    onTap = { onAlphaTap(letter) },
                    modifier = Modifier.weight(10.2f).fillMaxHeight(),
                )
            }
            SimpleKey(
                label = "'",
                palette = palette,
                isControl = true,
                fontSize = 16.sp,
                cornerRadius = 6.dp,
                hapticEnabled = hapticEnabled,
                onTap = { onDirectCommit("'") },
                modifier = Modifier.weight(8.2f).fillMaxHeight(),
            )
        }

        // Row 4: [⇧] z x c v b n m , .
        Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
            val shiftLabel = when (shiftState) {
                ShiftState.OFF -> "⇧"
                ShiftState.SINGLE -> "⬆"
                ShiftState.CAPS_LOCK -> "⇪"
            }
            SimpleKey(
                label = shiftLabel,
                palette = palette,
                isControl = true,
                accentBackground = if (shiftState != ShiftState.OFF) accentBg else null,
                accentText = if (shiftState != ShiftState.OFF) accent else palette.keyText,
                borderColor = if (shiftState == ShiftState.CAPS_LOCK) accent else null,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                cornerRadius = 6.dp,
                hapticEnabled = hapticEnabled,
                onTap = onShiftTap,
                modifier = Modifier.weight(14f).fillMaxHeight(),
            )
            listOf("z", "x", "c", "v", "b", "n", "m").forEach { letter ->
                SimpleKey(
                    label = if (isUpper) letter.uppercase() else letter,
                    palette = palette,
                    fontSize = 18.sp,
                    cornerRadius = 6.dp,
                    hapticEnabled = hapticEnabled,
                    onTap = { onAlphaTap(letter) },
                    modifier = Modifier.weight(9.6f).fillMaxHeight(),
                )
            }
            SimpleKey(
                label = "_",
                palette = palette,
                isControl = true,
                fontSize = 16.sp,
                cornerRadius = 6.dp,
                hapticEnabled = hapticEnabled,
                onTap = { onDirectCommit("_") },
                modifier = Modifier.weight(9.4f).fillMaxHeight(),
            )
            SimpleKey(
                label = ".",
                palette = palette,
                isControl = true,
                fontSize = 18.sp,
                cornerRadius = 6.dp,
                hapticEnabled = hapticEnabled,
                onTap = { onDirectCommit(".") },
                modifier = Modifier.weight(9.4f).fillMaxHeight(),
            )
        }
    }
}

/**
 * 123 Number Pad core (4 rows x 5 columns).
 * Row 1 Right = InvariantDeleteKey (weight 16/100) — identical coordinates in all 4 modes.
 */
@Composable
fun NumPadCore(
    hapticEnabled: Boolean,
    palette: KeyboardPalette,
    onDirectCommit: (String) -> Unit,
    onSymbolAction: (QuickSymbolAction) -> Unit,
    onDeleteTap: () -> Unit,
    onDeleteSwipeClear: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(CORE_HEIGHT)
            .padding(horizontal = 3.dp),
    ) {
        // Row 1: [+] [7] [8] [9] [⌫]
        Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
            SimpleKey("+", Modifier.weight(16f).fillMaxHeight(), palette = palette, isControl = true, hapticEnabled = hapticEnabled) { onDirectCommit("+") }
            SimpleKey("7", Modifier.weight(22.6f).fillMaxHeight(), palette = palette, fontSize = 20.sp, hapticEnabled = hapticEnabled) { onDirectCommit("7") }
            SimpleKey("8", Modifier.weight(22.7f).fillMaxHeight(), palette = palette, fontSize = 20.sp, hapticEnabled = hapticEnabled) { onDirectCommit("8") }
            SimpleKey("9", Modifier.weight(22.7f).fillMaxHeight(), palette = palette, fontSize = 20.sp, hapticEnabled = hapticEnabled) { onDirectCommit("9") }
            InvariantDeleteKey(
                palette = palette,
                hapticEnabled = hapticEnabled,
                onTapDelete = onDeleteTap,
                onSwipeLeftClear = onDeleteSwipeClear,
                modifier = Modifier.weight(TOP_RIGHT_DELETE_WEIGHT).fillMaxHeight(),
            )
        }
        // Row 2: [-] [4] [5] [6] [()]
        Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
            SimpleKey("-", Modifier.weight(16f).fillMaxHeight(), palette = palette, isControl = true, hapticEnabled = hapticEnabled) { onDirectCommit("-") }
            SimpleKey("4", Modifier.weight(22.6f).fillMaxHeight(), palette = palette, fontSize = 20.sp, hapticEnabled = hapticEnabled) { onDirectCommit("4") }
            SimpleKey("5", Modifier.weight(22.7f).fillMaxHeight(), palette = palette, fontSize = 20.sp, hapticEnabled = hapticEnabled) { onDirectCommit("5") }
            SimpleKey("6", Modifier.weight(22.7f).fillMaxHeight(), palette = palette, fontSize = 20.sp, hapticEnabled = hapticEnabled) { onDirectCommit("6") }
            SimpleKey("()", Modifier.weight(16f).fillMaxHeight(), palette = palette, isControl = true, fontSize = 15.sp, hapticEnabled = hapticEnabled) {
                onSymbolAction(QuickSymbolAction("()", cursorOffsetFromEnd = 1))
            }
        }
        // Row 3: [*] [1] [2] [3] [:]
        Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
            SimpleKey("*", Modifier.weight(16f).fillMaxHeight(), palette = palette, isControl = true, hapticEnabled = hapticEnabled) { onDirectCommit("*") }
            SimpleKey("1", Modifier.weight(22.6f).fillMaxHeight(), palette = palette, fontSize = 20.sp, hapticEnabled = hapticEnabled) { onDirectCommit("1") }
            SimpleKey("2", Modifier.weight(22.7f).fillMaxHeight(), palette = palette, fontSize = 20.sp, hapticEnabled = hapticEnabled) { onDirectCommit("2") }
            SimpleKey("3", Modifier.weight(22.7f).fillMaxHeight(), palette = palette, fontSize = 20.sp, hapticEnabled = hapticEnabled) { onDirectCommit("3") }
            SimpleKey(":", Modifier.weight(16f).fillMaxHeight(), palette = palette, isControl = true, hapticEnabled = hapticEnabled) { onDirectCommit(":") }
        }
        // Row 4: [/] [0] [.] [,] [=]
        Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
            SimpleKey("/", Modifier.weight(16f).fillMaxHeight(), palette = palette, isControl = true, hapticEnabled = hapticEnabled) { onDirectCommit("/") }
            SimpleKey("0", Modifier.weight(22.6f).fillMaxHeight(), palette = palette, fontSize = 20.sp, hapticEnabled = hapticEnabled) { onDirectCommit("0") }
            SimpleKey(".", Modifier.weight(22.7f).fillMaxHeight(), palette = palette, fontSize = 20.sp, hapticEnabled = hapticEnabled) { onDirectCommit(".") }
            SimpleKey(",", Modifier.weight(22.7f).fillMaxHeight(), palette = palette, fontSize = 20.sp, hapticEnabled = hapticEnabled) { onDirectCommit(",") }
            SimpleKey("=", Modifier.weight(16f).fillMaxHeight(), palette = palette, isControl = true, hapticEnabled = hapticEnabled) { onDirectCommit("=") }
        }
    }
}

/**
 * Single-screen categorized Symbol palette core (Row 1 = categories + Top-Right ⌫, Rows 2-4 = 24 fixed symbols).
 */
@Composable
fun SymbolGridCore(
    selectedCategory: SymbolCategory,
    hapticEnabled: Boolean,
    palette: KeyboardPalette,
    onSelectCategory: (SymbolCategory) -> Unit,
    onSymbolAction: (QuickSymbolAction) -> Unit,
    onDeleteTap: () -> Unit,
    onDeleteSwipeClear: () -> Unit,
) {
    val accent = KeyboardMode.SYMBOL.accentColor(palette.isDark)
    val accentBg = KeyboardMode.SYMBOL.accentContainerColor(palette.isDark)
    val tiles = SymbolCatalog.tilesFor(selectedCategory)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(CORE_HEIGHT)
            .padding(horizontal = 3.dp),
    ) {
        // Row 1: 4 Category tabs (21% each = 84%) + [⌫ 16%]
        Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
            SymbolCategory.entries.forEach { cat ->
                val isSelected = cat == selectedCategory
                SimpleKey(
                    label = cat.label,
                    palette = palette,
                    isControl = true,
                    accentBackground = if (isSelected) accentBg else null,
                    accentText = if (isSelected) accent else palette.keySubText,
                    borderColor = if (isSelected) accent.copy(alpha = 0.8f) else null,
                    fontSize = 13.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    hapticEnabled = hapticEnabled,
                    onTap = { onSelectCategory(cat) },
                    modifier = Modifier.weight(21f).fillMaxHeight(),
                )
            }
            InvariantDeleteKey(
                palette = palette,
                hapticEnabled = hapticEnabled,
                onTapDelete = onDeleteTap,
                onSwipeLeftClear = onDeleteSwipeClear,
                modifier = Modifier.weight(TOP_RIGHT_DELETE_WEIGHT).fillMaxHeight(),
            )
        }

        // Rows 2-4: 3 rows x 8 fixed symbol tiles
        for (rowIdx in 0 until 3) {
            Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
                for (colIdx in 0 until 8) {
                    val tile = tiles.getOrNull(rowIdx * 8 + colIdx)
                    if (tile != null) {
                        SimpleKey(
                            label = tile.label,
                            palette = palette,
                            fontSize = if (tile.label.length >= 2) 14.sp else 17.sp,
                            cornerRadius = 6.dp,
                            hapticEnabled = hapticEnabled,
                            onTap = { onSymbolAction(tile.action) },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    } else {
                        androidx.compose.foundation.layout.Spacer(
                            modifier = Modifier.weight(1f).fillMaxSize()
                        )
                    }
                }
            }
        }
    }
}

/**
 * Categorized Emoji core (same 184dp height & invariant Top-Right ⌫ width 16/100 as all other modes).
 * Row 1: 5 Category tabs (84%) + [⌫ 16%]
 * Rows 2-4: Vertically scrollable 8-column grid of emojis.
 */
@Composable
fun EmojiGridCore(
    selectedCategory: EmojiCategory,
    recentEmojis: List<String>,
    hapticEnabled: Boolean,
    palette: KeyboardPalette,
    onSelectCategory: (EmojiCategory) -> Unit,
    onEmojiTap: (String) -> Unit,
    onDeleteTap: () -> Unit,
    onDeleteSwipeClear: () -> Unit,
) {
    val accent = KeyboardMode.EMOJI.accentColor(palette.isDark)
    val accentBg = KeyboardMode.EMOJI.accentContainerColor(palette.isDark)
    val emojis = EmojiCatalog.emojisFor(selectedCategory, recentEmojis)
    val haptic = LocalHapticFeedback.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(CORE_HEIGHT)
            .padding(horizontal = 3.dp),
    ) {
        // Row 1 (46dp): 5 Category tabs (16.8% each = 84%) + [⌫ 16%]
        Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
            EmojiCategory.entries.forEach { cat ->
                val isSelected = cat == selectedCategory
                SimpleKey(
                    label = cat.label,
                    palette = palette,
                    isControl = true,
                    accentBackground = if (isSelected) accentBg else null,
                    accentText = if (isSelected) accent else palette.keySubText,
                    borderColor = if (isSelected) accent.copy(alpha = 0.8f) else null,
                    fontSize = 11.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    hapticEnabled = hapticEnabled,
                    onTap = { onSelectCategory(cat) },
                    modifier = Modifier.weight(16.8f).fillMaxHeight(),
                )
            }
            InvariantDeleteKey(
                palette = palette,
                hapticEnabled = hapticEnabled,
                onTapDelete = onDeleteTap,
                onSwipeLeftClear = onDeleteSwipeClear,
                modifier = Modifier.weight(TOP_RIGHT_DELETE_WEIGHT).fillMaxHeight(),
            )
        }

        // Rows 2-4 (138dp): Smooth scrollable 8-column emoji grid
        LazyVerticalGrid(
            columns = GridCells.Fixed(8),
            modifier = Modifier
                .fillMaxWidth()
                .weight(3f)
                .padding(top = 2.dp),
        ) {
            items(emojis, key = { "${selectedCategory.name}_$it" }) { emoji ->
                Box(
                    modifier = Modifier
                        .height(44.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            if (hapticEnabled) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            onEmojiTap(emoji)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = emoji,
                        fontSize = 23.sp,
                    )
                }
            }
        }
    }
}
