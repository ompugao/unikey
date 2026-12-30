package dev.unikey.ui.keyboard

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import dev.unikey.ime.InlineAutofillState
import kotlin.math.roundToInt

/**
 * Hosts Android 11+ InlineContentView chips inside a native HorizontalScrollView so
 * SurfaceControlViewHost clipping and touch events work reliably inside Jetpack Compose.
 */
@Composable
fun InlineAutofillStrip(
    state: InlineAutofillState,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        modifier = modifier.fillMaxHeight(),
        factory = { context ->
            val container = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
            }
            HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                isFillViewport = false
                clipToPadding = true
                clipChildren = true
                addView(container)
                tag = container
            }
        },
        update = { scrollView ->
            val container = scrollView.tag as LinearLayout
            val renderedGen = container.tag as? Long
            if (renderedGen == state.generation) return@AndroidView

            container.removeAllViews()
            val gapPx = (6f * scrollView.resources.displayMetrics.density).roundToInt()
            state.views.forEachIndexed { idx, chipView ->
                (chipView.parent as? ViewGroup)?.removeView(chipView)
                val lp = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    if (idx > 0) {
                        marginStart = gapPx
                    }
                }
                container.addView(chipView, lp)
            }
            container.tag = state.generation
            scrollView.scrollTo(0, 0)
        },
    )
}
