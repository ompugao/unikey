package dev.unikey.ui.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.unikey.converter.model.FlickDirection
import dev.unikey.converter.model.InvariantQuickSymbols
import dev.unikey.converter.model.KeyboardMode
import dev.unikey.converter.model.QuickSymbolSpec

/**
 * Invariant 10-slot quick-symbol bar fixed at the exact same coordinates across all 4 modes.
 * Leftmost 4 slots automatically display ASCII (, . ? !) when in ALPHA mode if enabled.
 */
@Composable
fun QuickSymbolBar(
    mode: KeyboardMode,
    autoAsciiInAlpha: Boolean,
    flickThresholdDp: Float,
    hapticEnabled: Boolean,
    palette: KeyboardPalette,
    onPreviewChange: (FlickPreviewState?) -> Unit,
    onQuickSymbol: (QuickSymbolSpec, FlickDirection) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .background(palette.background)
            .padding(horizontal = 3.dp, vertical = 1.dp),
    ) {
        InvariantQuickSymbols.defaultSpecs.forEach { spec ->
            QuickSymbolKeyView(
                spec = spec,
                mode = mode,
                autoAsciiInAlpha = autoAsciiInAlpha,
                palette = palette,
                flickThresholdDp = flickThresholdDp,
                hapticEnabled = hapticEnabled,
                onPreviewChange = onPreviewChange,
                onCommit = { dir -> onQuickSymbol(spec, dir) },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
        }
    }
}
